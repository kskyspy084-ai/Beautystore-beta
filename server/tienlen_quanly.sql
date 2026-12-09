-- =====================================================================
-- MINI GAME - THỐNG KÊ CHO NHÂN VIÊN (web / app quản lý, mục "Mini game")
-- Chạy sau tienlen.sql (đã gộp vào schema.sql).
-- =====================================================================
create or replace function public.game_admin_stats(p_days int default 14) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare v_from bigint;
begin
  if not public.is_member() then raise exception 'Chỉ nhân viên cửa hàng xem được'; end if;
  v_from := (extract(epoch from (date_trunc('day', now() at time zone 'Asia/Ho_Chi_Minh') - make_interval(days => greatest(p_days, 1) - 1))
             at time zone 'Asia/Ho_Chi_Minh') * 1000)::bigint;
  return jsonb_build_object(
    'days', (select coalesce(jsonb_agg(jsonb_build_object('day', d, 'hands', hands, 'players', players) order by d desc), '[]') from (
        select to_char(to_timestamp(created_at / 1000.0) at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD') d,
               count(distinct (room_id, hand_no)) hands, count(distinct auth_id) players
          from public.game_results where created_at >= v_from group by 1) s),
    'total_hands', (select count(distinct (room_id, hand_no)) from public.game_results),
    'total_players', (select count(distinct auth_id) from public.game_results),
    'playing_now', (select count(*) from public.game_rooms where status = 'playing' and updated_at > public.now_ms() - 300000),
    'open_rooms', (select count(*) from public.game_rooms where status <> 'playing' and updated_at > public.now_ms() - 3 * 3600000));
end $$;
revoke all on function public.game_admin_stats(int) from public, anon;
grant execute on function public.game_admin_stats(int) to authenticated;

-- Bảng xếp hạng cho nhân viên: kèm số điện thoại để liên hệ trao quà
create or replace function public.game_admin_leaderboard(p_period text default 'week') returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare v_from bigint;
begin
  if not public.is_member() then raise exception 'Chỉ nhân viên cửa hàng xem được'; end if;
  v_from := case p_period
    when 'week' then (extract(epoch from date_trunc('week', now() at time zone 'Asia/Ho_Chi_Minh') at time zone 'Asia/Ho_Chi_Minh') * 1000)::bigint
    when 'month' then (extract(epoch from date_trunc('month', now() at time zone 'Asia/Ho_Chi_Minh') at time zone 'Asia/Ho_Chi_Minh') * 1000)::bigint
    else 0 end;
  return (select coalesce(jsonb_agg(x order by (x->>'points')::int desc, (x->>'wins')::int desc), '[]') from (
    select jsonb_build_object('name', max(r.name), 'phone', coalesce(max(a.phone), ''), 'staff', bool_or(a.auth_id is null),
             'points', sum(r.points), 'wins', count(*) filter (where r.place = 1), 'games', count(*), 'last', max(r.created_at)) x
      from public.game_results r left join public.customer_accounts a on a.auth_id = r.auth_id
     where r.created_at >= v_from
     group by r.auth_id
     order by sum(r.points) desc, count(*) filter (where r.place = 1) desc
     limit 50) s);
end $$;
revoke all on function public.game_admin_leaderboard(text) from public, anon;
grant execute on function public.game_admin_leaderboard(text) to authenticated;
