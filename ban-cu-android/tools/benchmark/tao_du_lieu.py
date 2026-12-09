# -*- coding: utf-8 -*-
"""
Tạo database mô phỏng BeautyStore cỡ lớn để đo tải trên máy tính.
Ví dụ:
    python tao_du_lieu.py                         (mặc định: 3000 mã hàng, 300000 hóa đơn, 5 năm)
    python tao_du_lieu.py --ma-hang 1500 --hoa-don 100000 --nam 3
"""
import sqlite3, random, time, os, sys, argparse, hashlib
try:
    sys.stdout.reconfigure(encoding='utf-8')   # hiển thị tiếng Việt đúng trên Windows
except Exception:
    pass
ap = argparse.ArgumentParser(description="Tạo database mô phỏng BeautyStore")
ap.add_argument("--ma-hang", type=int, default=3000, help="số mã hàng (mặc định 3000)")
ap.add_argument("--ton-kho", type=int, default=4000, help="tổng số sản phẩm đang tồn (mặc định 4000)")
ap.add_argument("--hoa-don", type=int, default=300000, help="số hóa đơn (mặc định 300000)")
ap.add_argument("--nam", type=int, default=5, help="số năm sử dụng (mặc định 5)")
ap.add_argument("--khach", type=int, default=15000, help="số khách hàng (mặc định 15000)")
ap.add_argument("--file", default="bench.db", help="tên file database tạo ra (mặc định bench.db)")
A = ap.parse_args()
random.seed(42)
DB=A.file
print(f"Đang tạo {DB}: {A.ma_hang} mã hàng, {A.ton_kho} tồn kho, {A.hoa_don} hóa đơn / {A.nam} năm, {A.khach} khách...")
if os.path.exists(DB): os.remove(DB)
con=sqlite3.connect(DB)
cur=con.cursor()
cur.executescript('''
PRAGMA journal_mode=WAL;
CREATE TABLE users (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, username TEXT NOT NULL, passwordHash TEXT NOT NULL, fullName TEXT NOT NULL, role TEXT NOT NULL, active INTEGER NOT NULL);
CREATE TABLE categories (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL);
CREATE TABLE products (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sku TEXT NOT NULL, name TEXT NOT NULL, barcode TEXT NOT NULL, imagePath TEXT NOT NULL, brand TEXT NOT NULL, origin TEXT NOT NULL, categoryId INTEGER, variant TEXT NOT NULL, unit TEXT NOT NULL, costPrice INTEGER NOT NULL, salePrice INTEGER NOT NULL, stock INTEGER NOT NULL, minStock INTEGER NOT NULL, trackExpiry INTEGER NOT NULL, description TEXT NOT NULL, active INTEGER NOT NULL, createdAt INTEGER NOT NULL);
CREATE UNIQUE INDEX index_products_sku ON products(sku); CREATE INDEX index_products_categoryId ON products(categoryId); CREATE INDEX index_products_barcode ON products(barcode);
CREATE TABLE batches (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, productId INTEGER NOT NULL, lotNumber TEXT NOT NULL, expiryDate INTEGER, manufactureDate INTEGER, quantity INTEGER NOT NULL, initialQuantity INTEGER NOT NULL, costPrice INTEGER NOT NULL, receiptId INTEGER, receiptCode TEXT NOT NULL, supplierId INTEGER, supplierName TEXT NOT NULL, createdAt INTEGER NOT NULL);
CREATE INDEX index_batches_productId ON batches(productId); CREATE INDEX index_batches_expiryDate ON batches(expiryDate); CREATE INDEX index_batches_supplierId ON batches(supplierId); CREATE INDEX index_batches_quantity_productId_expiryDate ON batches(quantity, productId, expiryDate);
CREATE TABLE suppliers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, address TEXT NOT NULL, note TEXT NOT NULL);
CREATE TABLE customers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, address TEXT NOT NULL, points INTEGER NOT NULL, createdAt INTEGER NOT NULL);
CREATE UNIQUE INDEX index_customers_phone ON customers(phone);
CREATE TABLE purchase_receipts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, code TEXT NOT NULL, supplierId INTEGER, supplierName TEXT NOT NULL, userId INTEGER NOT NULL, userName TEXT NOT NULL, total INTEGER NOT NULL, note TEXT NOT NULL, createdAt INTEGER NOT NULL);
CREATE INDEX index_purchase_receipts_createdAt ON purchase_receipts(createdAt); CREATE INDEX index_purchase_receipts_supplierId ON purchase_receipts(supplierId);
CREATE TABLE purchase_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, receiptId INTEGER NOT NULL, productId INTEGER NOT NULL, productName TEXT NOT NULL, quantity INTEGER NOT NULL, unitCost INTEGER NOT NULL, lotNumber TEXT NOT NULL, expiryDate INTEGER, manufactureDate INTEGER);
CREATE INDEX index_purchase_items_receiptId ON purchase_items(receiptId); CREATE INDEX index_purchase_items_productId ON purchase_items(productId);
CREATE TABLE orders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, code TEXT NOT NULL, customerId INTEGER, customerName TEXT NOT NULL, customerPhone TEXT NOT NULL, userId INTEGER NOT NULL, userName TEXT NOT NULL, subtotal INTEGER NOT NULL, discount INTEGER NOT NULL, pointsUsed INTEGER NOT NULL, pointsEarned INTEGER NOT NULL, total INTEGER NOT NULL, totalCost INTEGER NOT NULL, paymentMethod TEXT NOT NULL, amountPaid INTEGER NOT NULL, status TEXT NOT NULL, note TEXT NOT NULL, createdAt INTEGER NOT NULL);
CREATE INDEX index_orders_createdAt ON orders(createdAt); CREATE INDEX index_orders_customerId ON orders(customerId);
CREATE TABLE order_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, orderId INTEGER NOT NULL, productId INTEGER NOT NULL, productName TEXT NOT NULL, quantity INTEGER NOT NULL, unitPrice INTEGER NOT NULL, unitCost INTEGER NOT NULL, batchId INTEGER, lotNumber TEXT NOT NULL, expiryDate INTEGER, discountShare INTEGER NOT NULL, supplierId INTEGER, supplierName TEXT NOT NULL);
CREATE INDEX index_order_items_orderId ON order_items(orderId); CREATE INDEX index_order_items_productId ON order_items(productId); CREATE INDEX index_order_items_batchId ON order_items(batchId); CREATE INDEX index_order_items_supplierId ON order_items(supplierId);
''')
DAY=86400000
NOW=int(time.time()*1000)
START=NOW-A.nam*365*DAY
t0=time.time()
# Mật khẩu băm SHA-256 giống ứng dụng -> nhập vào app đăng nhập được: admin/admin123, nhanvien/123456
H=lambda p: hashlib.sha256(p.encode()).hexdigest()
cur.execute("INSERT INTO users VALUES (1,'admin',?,'Quản trị viên','ADMIN',1),(2,'nhanvien',?,'Thu Hương','STAFF',1)",(H("admin123"),H("123456")))
cats=["Chăm sóc da","Chống nắng","Trang điểm","Chăm sóc tóc","Chăm sóc cơ thể","Nước hoa","Dụng cụ trang điểm"]
cur.executemany("INSERT INTO categories(name) VALUES (?)",[(c,) for c in cats])
NSUP=30
cur.executemany("INSERT INTO suppliers(name,phone,address,note) VALUES (?,?,?,?)",[(f"Nhà cung cấp {i+1}",f"09{i:08d}","Hà Nội","") for i in range(NSUP)])
brands=["La Roche-Posay","Bioderma","CeraVe","Innisfree","Cocoon","Anessa","Maybelline","MAC","Romand","Tsubaki","L'Oréal","Vaseline","Dior","Laneige","Some By Mi","Klairs","Hada Labo","Senka","Vichy","Eucerin"]
NP=A.ma_hang
prods=[]
for i in range(NP):
    cost=random.choice(range(30,2000,5))*1000
    price=int(cost*random.uniform(1.25,1.6)/1000)*1000
    track=0 if i%10==0 else 1
    prods.append((f"SP{i:05d}",f"Sản phẩm mỹ phẩm số {i+1}",f"893{i:010d}","",random.choice(brands),"Hàn Quốc",random.randint(1,7),"50ml","Chai",cost,price,0,3,track,"",1,START))
cur.executemany("INSERT INTO products(sku,name,barcode,imagePath,brand,origin,categoryId,variant,unit,costPrice,salePrice,stock,minStock,trackExpiry,description,active,createdAt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",prods)
NCUS=A.khach
cur.executemany("INSERT INTO customers(name,phone,address,points,createdAt) VALUES (?,?,?,?,?)",[(f"Khách hàng {i+1}",f"08{i:08d}","",random.randint(0,300),START+random.randint(0,5*365)*DAY) for i in range(NCUS)])
con.commit()

# Phiếu nhập: 5 năm x ~6 phiếu/tuần = ~1560 phiếu, mỗi phiếu ~40 dòng => ~62k lô
receipts=[];pitems=[];batches=[]
rid=0;bid=0
weeks=A.nam*52
for w in range(weeks):
    for k in range(6):
        rid+=1
        t=START+w*7*DAY+k*DAY
        sup=random.randint(1,NSUP)
        lines=random.sample(range(1,NP+1),40)
        total=0
        for pid in lines:
            bid+=1
            cost=prods[pid-1][9]
            q=random.randint(5,30)
            exp=t+random.randint(365,1100)*DAY if prods[pid-1][13] else None
            pitems.append((rid,pid,prods[pid-1][1],q,cost,f"L{bid}",exp,None))
            batches.append([pid,f"L{bid}",exp,None,0,q,cost,rid,f"PN{rid:06d}",sup,f"Nhà cung cấp {sup}",t])
            total+=q*cost
        receipts.append((f"PN{rid:06d}",sup,f"Nhà cung cấp {sup}",1,"Admin",total,"",t))
cur.executemany("INSERT INTO purchase_receipts(code,supplierId,supplierName,userId,userName,total,note,createdAt) VALUES (?,?,?,?,?,?,?,?)",receipts)
cur.executemany("INSERT INTO purchase_items(receiptId,productId,productName,quantity,unitCost,lotNumber,expiryDate,manufactureDate) VALUES (?,?,?,?,?,?,?,?)",pitems)
# Tồn hiện tại 4000 sản phẩm: chia vào các lô gần nhất
recent=list(range(max(0,len(batches)-max(6000,len(batches)//10)),len(batches)))
left=A.ton_kho
guard=0
while left>0 and guard<10_000_000:
    guard+=1
    b=random.choice(recent); add=min(left,random.randint(1,4),batches[b][5]-batches[b][4])  # không vượt số đã nhập
    if add<=0: continue
    batches[b][4]+=add; left-=add
# vài lô sắp hết hạn
for b in random.sample(recent,min(120,len(recent))):
    if batches[b][2] is not None: batches[b][2]=NOW+random.randint(-30,90)*DAY; batches[b][4]=max(batches[b][4],min(1,batches[b][5]))
cur.executemany("INSERT INTO batches(productId,lotNumber,expiryDate,manufactureDate,quantity,initialQuantity,costPrice,receiptId,receiptCode,supplierId,supplierName,createdAt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",batches)
stock={}
for b in batches: stock[b[0]]=stock.get(b[0],0)+b[4]
cur.executemany("UPDATE products SET stock=? WHERE id=?",[(v,k) for k,v in stock.items()])
# Danh sách lô theo từng sản phẩm (để dòng hàng luôn trỏ đúng lô của chính sản phẩm đó)
prod_batches={}
for i,b in enumerate(batches): prod_batches.setdefault(b[0],[]).append(i+1)
stocked=list(prod_batches.keys())
con.commit()
print("receipts",len(receipts),"batches",len(batches),"stock",sum(stock.values()))

# 300.000 hóa đơn trong 5 năm
NORD=A.hoa_don
pm=["Tiền mặt","Chuyển khoản","Quẹt thẻ","Ví điện tử"]
orders=[];items=[]
oid=0
span=NOW-START
for i in range(NORD):
    oid+=1
    t=START+int(span*i/NORD)+random.randint(0,3600000)
    n=random.choices([1,2,3,4,5],[40,30,15,10,5])[0]
    sub=0;cost=0;lines=[]
    for _ in range(n):
        pid=random.randint(1,NP)
        if pid not in prod_batches: pid=random.choice(stocked)
        p=prods[pid-1]; q=random.choice([1,1,1,2,2,3])
        b=random.choice(prod_batches[pid]); bc=batches[b-1][6]; sup=batches[b-1][9]
        lines.append([oid,pid,p[1],q,p[10],bc,b,f"L{b}",batches[b-1][2],0,sup,f"Nhà cung cấp {sup}"])
        sub+=q*p[10]; cost+=q*bc
    disc=(sub//10//1000*1000) if random.random()<0.15 else 0
    # Chia giảm giá cho từng dòng theo tỷ lệ tiền hàng (phần lẻ dồn vào dòng lớn nhất) - giống ứng dụng
    if disc>0:
        used=0; largest=0
        for k,l in enumerate(lines):
            l[9]=l[3]*l[4]*disc//sub; used+=l[9]
            if l[3]*l[4]>lines[largest][3]*lines[largest][4]: largest=k
        lines[largest][9]+=disc-used
    items.extend(tuple(l) for l in lines)
    cus=random.randint(1,NCUS) if random.random()<0.6 else None
    status="CANCELLED" if random.random()<0.01 else "COMPLETED"
    orders.append((f"HD{oid:07d}",cus,f"Khách hàng {cus}" if cus else "Khách lẻ",f"08{cus:08d}" if cus else "",2,"Thu Hương",sub,disc,0,(sub-disc)//100000 if cus else 0,sub-disc,cost,random.choice(pm),sub-disc,status,"",t))
    if len(orders)>=20000:
        cur.executemany("INSERT INTO orders(code,customerId,customerName,customerPhone,userId,userName,subtotal,discount,pointsUsed,pointsEarned,total,totalCost,paymentMethod,amountPaid,status,note,createdAt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",orders)
        cur.executemany("INSERT INTO order_items(orderId,productId,productName,quantity,unitPrice,unitCost,batchId,lotNumber,expiryDate,discountShare,supplierId,supplierName) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",items)
        orders=[];items=[]
if orders:
    cur.executemany("INSERT INTO orders(code,customerId,customerName,customerPhone,userId,userName,subtotal,discount,pointsUsed,pointsEarned,total,totalCost,paymentMethod,amountPaid,status,note,createdAt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",orders)
    cur.executemany("INSERT INTO order_items(orderId,productId,productName,quantity,unitPrice,unitCost,batchId,lotNumber,expiryDate,discountShare,supplierId,supplierName) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",items)
con.commit()
cur.execute("ANALYZE")
cur.execute("PRAGMA wal_checkpoint(TRUNCATE)")
for t in ["products","batches","customers","purchase_receipts","purchase_items","orders","order_items"]:
    print(t, cur.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0])
con.close()
print("Thời gian tạo: %.1fs, dung lượng DB: %.1f MB"%(time.time()-t0, os.path.getsize(DB)/1e6))
print("Xong! Chạy tiếp: python do_toc_do.py" + ("" if DB=="bench.db" else f" --file {DB}"))
