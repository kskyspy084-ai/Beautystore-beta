-- =====================================================================
-- MINI GAME - TRỪ ĐIỂM GIẢI NGAY TRONG VÁN KHI BỊ CHẶT (chạy sau tienlen_giai.sql)
-- Bị chặt heo / đôi heo / tứ quý / đôi thông: người bị chặt mất điểm giải, người chặt được cộng đúng số đó (ngay lúc chặt).
-- Chặt chồng (chặt lại người vừa chặt) cũng tính như một lần chặt mới.
-- =====================================================================
alter table public.game_seasons add column if not exists pts_chop_heo int not null default 10;      -- chặt 1 heo đen (♠ ♣)
alter table public.game_seasons add column if not exists pts_chop_heo_do int not null default 20;   -- chặt 1 heo đỏ (♦ ♥)
alter table public.game_seasons add column if not exists pts_chop_bomb int not null default 30;     -- chặt tứ quý / đôi thông

-- Chuyển điểm giải từ người bị chặt sang người chặt -> số điểm thực chuyển (0 nếu không có giải / một bên đã hết lượt tính điểm)
create or replace function public.game_season_chop(p_chopper uuid, p_chopper_name text, p_victim uuid, p_victim_name text, p_pts int) returns int
language plpgsql security definer set search_path = public as $$
declare s public.game_seasons; a public.game_season_scores; b public.game_season_scores; v int;
begin
  if p_pts is null or p_pts <= 0 or p_chopper = p_victim then return 0; end if;
  s := public.game_active_season();
  if s.id is null then return 0; end if;
  insert into public.game_season_scores (season_id, auth_id, name, points) values (s.id, p_chopper, p_chopper_name, s.start_points), (s.id, p_victim, p_victim_name, s.start_points)
  on conflict (season_id, auth_id) do nothing;
  select * into a from public.game_season_scores where season_id = s.id and auth_id = p_chopper for update;
  select * into b from public.game_season_scores where season_id = s.id and auth_id = p_victim for update;
  -- chỉ tính khi cả hai còn trong lượt tính điểm (chưa đủ số ván tối đa, còn điểm)
  if a.hands >= s.max_hands or b.hands >= s.max_hands or a.points <= 0 or b.points <= 0 then return 0; end if;
  v := least(p_pts, b.points);
  update public.game_season_scores set points = points - v, last_at = public.now_ms() where season_id = s.id and auth_id = p_victim;
  update public.game_season_scores set points = points + v, last_at = public.now_ms() where season_id = s.id and auth_id = p_chopper;
  return v;
end $$;

-- Đánh bài (thay bản trong tienlen.sql): thêm tính điểm chặt
create or replace function public.game_do_play(p_room bigint, p_seat int, p_cards int[]) returns void
language plpgsql security definer set search_path = public as $$
declare r public.game_rooms; v_hand int[]; c jsonb; v_rest int[]; v_name text; v_auth uuid;
        v_pt text; v_chop boolean := false; v_what text; v_pts int := 0; v_moved int := 0; s public.game_seasons;
        v_victim int; v_vauth uuid; v_vname text; x int;
begin
  select * into r from public.game_rooms where id = p_room;
  select hand, name, auth_id into v_hand, v_name, v_auth from public.game_players where room_id = p_room and seat = p_seat;
  if not (p_cards <@ v_hand) then raise exception 'Bạn không có những lá này'; end if;
  c := public.game_classify(p_cards);
  if c is null then raise exception 'Bộ bài không hợp lệ'; end if;
  if r.must_card is not null and not (r.must_card = any (p_cards)) then raise exception 'Ván đầu phải đánh lá nhỏ nhất trước'; end if;
  if not public.game_beats(c, r.prev) then raise exception 'Bộ này không chặn được bài trên bàn'; end if;

  -- Có phải chặt không: bộ bị đè là heo / đôi heo / tứ quý / đôi thông, và đè bằng tứ quý hoặc đôi thông
  if r.prev is not null and (c->>'type') in ('quad', 'pairs') then
    v_pt := r.prev->>'type';
    if (v_pt in ('single', 'pair') and ((r.prev->>'top')::int / 4) = 12) or v_pt in ('quad', 'pairs') then
      v_chop := true;
      v_what := case when v_pt = 'single' then 'heo' when v_pt = 'pair' then 'đôi heo' when v_pt = 'quad' then 'tứ quý' else (r.prev->>'len') || ' đôi thông' end;
      s := public.game_active_season();
      if s.id is not null then
        if v_pt in ('single', 'pair') then
          for x in select jsonb_array_elements_text(r.prev->'cards')::int loop
            v_pts := v_pts + case when x % 4 >= 2 then s.pts_chop_heo_do else s.pts_chop_heo end;
          end loop;
        else
          v_pts := s.pts_chop_bomb;
        end if;
        v_victim := (r.prev->>'seat')::int;
        select auth_id, name into v_vauth, v_vname from public.game_players where room_id = p_room and seat = v_victim;
        if v_vauth is not null then v_moved := public.game_season_chop(v_auth, v_name, v_vauth, v_vname, v_pts); end if;
      end if;
    end if;
  end if;

  select coalesce(array_agg(x2 order by x2), '{}') into v_rest from unnest(v_hand) x2 where not (x2 = any (p_cards));
  update public.game_players set hand = v_rest where room_id = p_room and seat = p_seat;
  update public.game_rooms set prev = c || jsonb_build_object('cards', to_jsonb((select array_agg(x3 order by x3) from unnest(p_cards) x3)), 'seat', p_seat,
                                                             'chop', case when v_chop then v_what end, 'moved', v_moved),
         lead = p_seat, must_card = null,
         finished = case when coalesce(array_length(v_rest, 1), 0) = 0 then finished || p_seat else finished end,
         last_action = v_name || case when v_chop then ' CHẶT ' || v_what || ' của ' || coalesce(v_vname, (select name from public.game_players where room_id = p_room and seat = (r.prev->>'seat')::int), '')
                                                   || case when v_moved > 0 then ' (+' || v_moved || ' điểm giải)' else '' end || '!'
                                      else ' đánh' end
   where id = p_room;
  perform public.game_advance(p_room, p_seat);
end $$;

-- Lưu giải (thay bản trong tienlen_giai.sql): thêm điểm chặt
create or replace function public.game_season_save(p jsonb) returns bigint
language plpgsql security definer set search_path = public as $$
declare v_id bigint := (p->>'id')::bigint; v_prizes jsonb := coalesce(p->'prizes', '[]');
begin
  if not public.has_perm('loyalty') then raise exception 'Cần quyền "Tích điểm & khuyến mại" để thiết lập giải'; end if;
  if nullif(trim(p->>'name'), '') is null then raise exception 'Chưa nhập tên giải'; end if;
  if (p->>'start_at')::bigint is null or (p->>'end_at')::bigint is null or (p->>'end_at')::bigint <= (p->>'start_at')::bigint then raise exception 'Thời gian giải không hợp lệ'; end if;
  if coalesce((p->>'start_points')::int, 0) <= 0 then raise exception 'Điểm ban đầu phải lớn hơn 0'; end if;
  if coalesce((p->>'max_hands')::int, 0) <= 0 then raise exception 'Số ván tối đa phải lớn hơn 0'; end if;
  if jsonb_typeof(v_prizes) <> 'array' then raise exception 'Giải thưởng không hợp lệ'; end if;
  if v_id is null then
    insert into public.game_seasons (name, start_at, end_at, start_points, max_hands, min_hands, pts_first, pts_second, pts_third, pts_last,
                                     pts_chop_heo, pts_chop_heo_do, pts_chop_bomb, prizes, note)
    values (trim(p->>'name'), (p->>'start_at')::bigint, (p->>'end_at')::bigint, (p->>'start_points')::int, (p->>'max_hands')::int,
            greatest(coalesce((p->>'min_hands')::int, 0), 0), coalesce((p->>'pts_first')::int, 30), coalesce((p->>'pts_second')::int, 10),
            coalesce((p->>'pts_third')::int, -10), coalesce((p->>'pts_last')::int, -30),
            greatest(coalesce((p->>'pts_chop_heo')::int, 10), 0), greatest(coalesce((p->>'pts_chop_heo_do')::int, 20), 0), greatest(coalesce((p->>'pts_chop_bomb')::int, 30), 0),
            v_prizes, coalesce(p->>'note', ''))
    returning id into v_id;
  else
    if exists (select 1 from public.game_seasons where id = v_id and status = 'awarded') then raise exception 'Giải đã trao thưởng, không sửa được'; end if;
    update public.game_seasons set name = trim(p->>'name'), start_at = (p->>'start_at')::bigint, end_at = (p->>'end_at')::bigint,
           start_points = (p->>'start_points')::int, max_hands = (p->>'max_hands')::int, min_hands = greatest(coalesce((p->>'min_hands')::int, 0), 0),
           pts_first = coalesce((p->>'pts_first')::int, 30), pts_second = coalesce((p->>'pts_second')::int, 10),
           pts_third = coalesce((p->>'pts_third')::int, -10), pts_last = coalesce((p->>'pts_last')::int, -30),
           pts_chop_heo = greatest(coalesce((p->>'pts_chop_heo')::int, 10), 0), pts_chop_heo_do = greatest(coalesce((p->>'pts_chop_heo_do')::int, 20), 0),
           pts_chop_bomb = greatest(coalesce((p->>'pts_chop_bomb')::int, 30), 0),
           prizes = v_prizes, note = coalesce(p->>'note', ''), status = coalesce(nullif(p->>'status', ''), status), updated_at = public.now_ms()
     where id = v_id;
  end if;
  return v_id;
end $$;

-- Giải hiện tại cho trang game: thêm điểm chặt
create or replace function public.game_season_current() returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare s public.game_seasons; me record;
begin
  s := public.game_active_season();
  if s.id is null then
    select * into s from public.game_seasons where status in ('active', 'awarded') and end_at < public.now_ms()
       and end_at > public.now_ms() - 14 * 86400000::bigint order by end_at desc limit 1;
  end if;
  if s.id is null then return null; end if;
  select * into me from public.game_season_ranked(s.id) r where r.auth_id = auth.uid();
  return jsonb_build_object(
    'id', s.id, 'name', s.name, 'start_at', s.start_at, 'end_at', s.end_at, 'running', s.status = 'active' and s.end_at >= public.now_ms(),
    'awarded', s.status = 'awarded', 'start_points', s.start_points, 'max_hands', s.max_hands, 'min_hands', s.min_hands,
    'pts', jsonb_build_array(s.pts_first, s.pts_second, s.pts_third, s.pts_last),
    'chop', jsonb_build_array(s.pts_chop_heo, s.pts_chop_heo_do, s.pts_chop_bomb), 'prizes', s.prizes, 'note', s.note,
    'top', (select coalesce(jsonb_agg(jsonb_build_object('rank', rank, 'name', name, 'points', points, 'hands', hands, 'wins', wins,
                     'eligible', eligible, 'me', auth_id = auth.uid()) order by rank), '[]')
              from public.game_season_ranked(s.id) where rank <= 20),
    'players', (select count(*) from public.game_season_scores where season_id = s.id),
    'me', case when auth.uid() is null then null when me.auth_id is null then jsonb_build_object('points', s.start_points, 'hands', 0, 'rank', null)
               else jsonb_build_object('points', me.points, 'hands', me.hands, 'rank', me.rank, 'wins', me.wins, 'eligible', me.eligible) end);
end $$;

-- Trạng thái bàn (thay bản trong tienlen.sql): thêm điểm giải của từng người
create or replace function public.game_state(p_room bigint) returns jsonb
language plpgsql security definer set search_path = public as $$
declare r public.game_rooms; v_seat int; s public.game_seasons;
begin
  v_seat := public.game_seat_of(p_room);
  if v_seat is null then raise exception 'Bạn không ở bàn này'; end if;
  perform public.game_timeout(p_room);
  update public.game_players set last_seen = public.now_ms() where room_id = p_room and seat = v_seat;
  select * into r from public.game_rooms where id = p_room;
  s := public.game_active_season();
  return jsonb_build_object(
    'season', case when s.id is not null then s.name end,
    'id', r.id, 'code', r.code, 'status', r.status, 'hand_no', r.hand_no, 'turn', r.turn, 'lead', r.lead, 'prev', r.prev,
    'must_card', r.must_card, 'passed', to_jsonb(r.passed), 'finished', to_jsonb(r.finished), 'last_action', r.last_action,
    'deadline_in', case when r.turn_deadline is null then null else greatest(0, r.turn_deadline - public.now_ms()) end,
    'version', r.version, 'is_host', r.host = auth.uid(), 'me', v_seat,
    'hand', (select to_jsonb(hand) from public.game_players where room_id = p_room and seat = v_seat),
    'players', (select jsonb_agg(jsonb_build_object('seat', seat, 'name', name, 'count', coalesce(array_length(hand, 1), 0),
                  'left', left_at is not null, 'online', last_seen > public.now_ms() - 15000, 'host', auth_id = r.host,
                  'spts', case when s.id is not null then coalesce((select sc.points from public.game_season_scores sc where sc.season_id = s.id and sc.auth_id = g.auth_id), s.start_points) end) order by seat)
                from public.game_players g where room_id = p_room),
    'results', case when r.status = 'finished' then (select jsonb_agg(jsonb_build_object('name', name, 'place', place, 'points', points) order by place)
                from public.game_results where room_id = p_room and hand_no = r.hand_no) end);
end $$;

revoke all on function public.game_season_chop(uuid, text, uuid, text, int) from public, anon, authenticated;
revoke all on function public.game_do_play(bigint, int, int[]) from public, anon, authenticated;
grant execute on function public.game_season_save(jsonb) to authenticated;
grant execute on function public.game_season_current() to anon, authenticated;
