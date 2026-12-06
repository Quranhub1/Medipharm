package medipharm.config;

import medipharm.security.PasswordHasher;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;

public final class Database {
    private static final Path DATA_DIR = Path.of(System.getProperty("user.home"), ".medipharm");
    private static final String URL = "jdbc:sqlite:" + DATA_DIR.resolve("Medipharm.db");
    private Database() {}
    public static Connection getConnection() throws SQLException {
        try { Files.createDirectories(DATA_DIR); }
        catch (IOException e) { throw new SQLException("Cannot create Medipharm data directory: " + DATA_DIR, e); }
        Connection c=DriverManager.getConnection(URL);
        try(Statement s=c.createStatement()){s.execute("PRAGMA foreign_keys=ON");s.execute("PRAGMA busy_timeout=10000");s.execute("PRAGMA journal_mode=WAL");s.execute("PRAGMA synchronous=NORMAL");}
        catch(SQLException e){c.close();throw e;} return c;
    }
    public static void initialize() throws SQLException {
        try(Connection c=getConnection();Statement s=c.createStatement()){
            s.executeUpdate("CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT NOT NULL UNIQUE,password_hash TEXT,password_salt TEXT,role TEXT NOT NULL DEFAULT 'CASHIER',active INTEGER NOT NULL DEFAULT 1,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,must_change_password INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS medicines(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,strength TEXT,price REAL NOT NULL DEFAULT 0 CHECK(price>=0),stock INTEGER NOT NULL DEFAULT 0 CHECK(stock>=0),voucher TEXT,batch TEXT,expiry TEXT,entry_date TEXT NOT NULL DEFAULT CURRENT_DATE,low_stock_level INTEGER NOT NULL DEFAULT 10)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS patients(id INTEGER PRIMARY KEY AUTOINCREMENT,patient_number TEXT UNIQUE,full_name TEXT NOT NULL,phone TEXT,age INTEGER,sex TEXT,allergies TEXT,notes TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS dispensing(id INTEGER PRIMARY KEY AUTOINCREMENT,medicine_id INTEGER NOT NULL,patient_id INTEGER,quantity INTEGER NOT NULL CHECK(quantity>0),unit_price REAL NOT NULL,total REAL NOT NULL,dispensed_by TEXT,diagnosis TEXT,prescription_ref TEXT,dispensed_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(medicine_id) REFERENCES medicines(id),FOREIGN KEY(patient_id) REFERENCES patients(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS suppliers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,contact_person TEXT,phone TEXT,email TEXT,address TEXT,created_at TEXT DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS purchases(id INTEGER PRIMARY KEY AUTOINCREMENT,supplier_id INTEGER,invoice_number TEXT,medicine_id INTEGER NOT NULL,quantity INTEGER NOT NULL CHECK(quantity>0),unit_cost REAL NOT NULL CHECK(unit_cost>=0),purchased_at TEXT DEFAULT CURRENT_TIMESTAMP,received_by TEXT,FOREIGN KEY(supplier_id) REFERENCES suppliers(id),FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT,action TEXT NOT NULL,details TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            addColumnIfMissing(c,"users","password_hash","TEXT");addColumnIfMissing(c,"users","password_salt","TEXT");addColumnIfMissing(c,"users","must_change_password","INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing(c,"medicines","low_stock_level","INTEGER NOT NULL DEFAULT 10");addColumnIfMissing(c,"medicines","barcode","TEXT");addColumnIfMissing(c,"medicines","category","TEXT");addColumnIfMissing(c,"medicines","cost_price","REAL NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"dispensing","patient_id","INTEGER REFERENCES patients(id)");addColumnIfMissing(c,"dispensing","diagnosis","TEXT");addColumnIfMissing(c,"dispensing","prescription_ref","TEXT");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sales(id INTEGER PRIMARY KEY AUTOINCREMENT,receipt_no TEXT NOT NULL UNIQUE,cashier_user_id INTEGER,cashier_username TEXT NOT NULL,subtotal REAL NOT NULL,discount REAL NOT NULL DEFAULT 0,total REAL NOT NULL,amount_paid REAL NOT NULL,change_due REAL NOT NULL DEFAULT 0,payment_method TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'COMPLETED',created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(cashier_user_id) REFERENCES users(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,medicine_id INTEGER NOT NULL,medicine_name TEXT NOT NULL,strength TEXT,batch TEXT,quantity INTEGER NOT NULL CHECK(quantity>0),unit_price REAL NOT NULL,line_total REAL NOT NULL,FOREIGN KEY(sale_id) REFERENCES sales(id) ON DELETE CASCADE,FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sale_payments(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,payment_method TEXT NOT NULL,amount REAL NOT NULL,reference TEXT,paid_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(sale_id) REFERENCES sales(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sale_refunds(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL UNIQUE,amount REAL NOT NULL,reason TEXT NOT NULL,refunded_by TEXT NOT NULL,refunded_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(sale_id) REFERENCES sales(id))");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_medicines_barcode ON medicines(barcode)");s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_sales_created ON sales(created_at)");s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_sale_items_sale ON sale_items(sale_id)");
            migrateLegacyMedicineTable(c);migrateLegacyUsers(c);bootstrapAdministrator(c);
        }
    }
    private static boolean tableExists(Connection c,String name)throws SQLException{try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")){p.setString(1,name);try(ResultSet r=p.executeQuery()){return r.next();}}}
    private static boolean columnExists(Connection c,String table,String column)throws SQLException{try(Statement s=c.createStatement();ResultSet r=s.executeQuery("PRAGMA table_info("+table+")")){while(r.next())if(column.equalsIgnoreCase(r.getString("name")))return true;}return false;}
    private static void addColumnIfMissing(Connection c,String table,String column,String definition)throws SQLException{if(!columnExists(c,table,column))try(Statement s=c.createStatement()){s.execute("ALTER TABLE "+table+" ADD COLUMN "+column+" "+definition);}}
    private static void migrateLegacyMedicineTable(Connection c)throws SQLException{if(!tableExists(c,"medicine"))return;try(Statement s=c.createStatement()){s.executeUpdate("INSERT OR IGNORE INTO medicines(id,name,price,stock,expiry) SELECT id,name,COALESCE(price,0),COALESCE(quantity,0),expiry_date FROM medicine");}}
    private static void migrateLegacyUsers(Connection c)throws SQLException{
        if(!columnExists(c,"users","password"))return;
        List<Integer> ids=new ArrayList<>();List<String> passwords=new ArrayList<>();
        try(PreparedStatement p=c.prepareStatement("SELECT id,password FROM users WHERE password IS NOT NULL AND (password_hash IS NULL OR password_hash='' OR password_salt IS NULL OR password_salt='')");ResultSet r=p.executeQuery()){while(r.next()){ids.add(r.getInt(1));passwords.add(r.getString(2));}}
        for(int i=0;i<ids.size();i++){String salt=PasswordHasher.newSalt();try(PreparedStatement p=c.prepareStatement("UPDATE users SET password_hash=?,password_salt=? WHERE id=?")){p.setString(1,PasswordHasher.hash(passwords.get(i),salt));p.setString(2,salt);p.setInt(3,ids.get(i));p.executeUpdate();}}
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM users WHERE password_hash IS NULL OR password_hash='' OR password_salt IS NULL OR password_salt=''")){if(r.next()&&r.getInt(1)>0)throw new SQLException("Some accounts have no usable password hash; legacy password data was retained.");}
        try(Statement s=c.createStatement()){s.execute("ALTER TABLE users DROP COLUMN password");}
    }
    private static void bootstrapAdministrator(Connection c)throws SQLException{
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM users WHERE role='ADMIN' AND active=1")){if(r.next()&&r.getInt(1)>0)return;}
        byte[] bytes=new byte[18];new SecureRandom().nextBytes(bytes);String password=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes),salt=PasswordHasher.newSalt();
        try(PreparedStatement p=c.prepareStatement("INSERT INTO users(username,password_hash,password_salt,role,active,must_change_password) VALUES('admin',?,?,'ADMIN',1,1)")){p.setString(1,PasswordHasher.hash(password,salt));p.setString(2,salt);p.executeUpdate();}
        try{Files.writeString(DATA_DIR.resolve("INITIAL_ADMIN_CREDENTIALS.txt"),"Username: admin\nTemporary password: "+password+"\nChange this password immediately after first login.\n",StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);}
        catch(IOException e){throw new SQLException("Administrator created but credentials file could not be written.",e);}
    }
    public static Path getDataDirectory(){return DATA_DIR;}
}
