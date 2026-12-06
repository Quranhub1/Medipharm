CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT NOT NULL UNIQUE,password TEXT,password_hash TEXT,password_salt TEXT,role TEXT NOT NULL DEFAULT 'CASHIER',active INTEGER NOT NULL DEFAULT 1,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS medicines(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,strength TEXT,price INTEGER NOT NULL DEFAULT 0 CHECK(price>=0),stock INTEGER NOT NULL DEFAULT 0 CHECK(stock>=0),voucher TEXT,batch TEXT,expiry TEXT,entry_date TEXT NOT NULL DEFAULT CURRENT_DATE,low_stock_level INTEGER NOT NULL DEFAULT 10);
CREATE TABLE IF NOT EXISTS patients(id INTEGER PRIMARY KEY AUTOINCREMENT,patient_number TEXT UNIQUE,full_name TEXT NOT NULL,phone TEXT,age INTEGER,sex TEXT,allergies TEXT,notes TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS dispensing(id INTEGER PRIMARY KEY AUTOINCREMENT,medicine_id INTEGER NOT NULL,patient_id INTEGER,quantity INTEGER NOT NULL CHECK(quantity>0),unit_price INTEGER NOT NULL,total INTEGER NOT NULL,dispensed_by TEXT,diagnosis TEXT,prescription_ref TEXT,dispensed_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(medicine_id) REFERENCES medicines(id),FOREIGN KEY(patient_id) REFERENCES patients(id));
CREATE TABLE IF NOT EXISTS suppliers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,contact_person TEXT,phone TEXT,email TEXT,address TEXT,created_at TEXT DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS purchases(id INTEGER PRIMARY KEY AUTOINCREMENT,supplier_id INTEGER,invoice_number TEXT,medicine_id INTEGER NOT NULL,quantity INTEGER NOT NULL CHECK(quantity>0),unit_cost INTEGER NOT NULL CHECK(unit_cost>=0),purchased_at TEXT DEFAULT CURRENT_TIMESTAMP,received_by TEXT,FOREIGN KEY(supplier_id) REFERENCES suppliers(id),FOREIGN KEY(medicine_id) REFERENCES medicines(id));
CREATE TABLE IF NOT EXISTS audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT,action TEXT NOT NULL,details TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP);

CREATE INDEX IF NOT EXISTS idx_medicines_name ON medicines(name);
CREATE INDEX IF NOT EXISTS idx_dispensing_medicine ON dispensing(medicine_id);
CREATE INDEX IF NOT EXISTS idx_dispensing_patient ON dispensing(patient_id);
CREATE INDEX IF NOT EXISTS idx_dispensing_dispensed_at ON dispensing(dispensed_at);

INSERT OR IGNORE INTO users(username,password,role) VALUES ('admin','admin123','ADMIN');
