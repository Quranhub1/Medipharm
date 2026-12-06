package medipharm.database;
import medipharm.config.Database;import medipharm.models.Patient;import java.sql.*;import java.util.*;
public final class PatientDAO {
    private PatientDAO(){}
    public static List<Patient> search(String term)throws SQLException{
        String q="%"+(term==null?"":term.trim())+"%";List<Patient> out=new ArrayList<>();
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT * FROM patients WHERE full_name LIKE ? OR patient_number LIKE ? OR phone LIKE ? ORDER BY full_name")){p.setString(1,q);p.setString(2,q);p.setString(3,q);try(ResultSet r=p.executeQuery()){while(r.next())out.add(map(r));}}return out;
    }
    public static void add(Patient p)throws SQLException{
        if(p.getFullName()==null||p.getFullName().isBlank())throw new IllegalArgumentException("Patient name is required");
        try(Connection c=Database.getConnection();PreparedStatement s=c.prepareStatement("INSERT INTO patients(patient_number,full_name,phone,age,sex,allergies,notes) VALUES(?,?,?,?,?,?,?)")){
            s.setString(1,p.getPatientNumber());s.setString(2,p.getFullName().trim());s.setString(3,p.getPhone());if(p.getAge()==null)s.setNull(4,Types.INTEGER);else s.setInt(4,p.getAge());s.setString(5,p.getSex());s.setString(6,p.getAllergies());s.setString(7,p.getNotes());s.executeUpdate();
        }
    }
    public static List<String> dispensingHistory(int patientId)throws SQLException{
        List<String> rows=new ArrayList<>();String sql="SELECT d.dispensed_at,m.name,d.quantity,d.total,d.dispensed_by FROM dispensing d JOIN medicines m ON m.id=d.medicine_id WHERE d.patient_id=? ORDER BY d.dispensed_at DESC";
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,patientId);try(ResultSet r=p.executeQuery()){while(r.next())rows.add(r.getString(1)+" | "+r.getString(2)+" | Qty "+r.getInt(3)+" | "+String.format(java.util.Locale.ROOT,"%.2f",r.getDouble(4))+" | "+r.getString(5));}}return rows;
    }
    private static Patient map(ResultSet r)throws SQLException{int a=r.getInt("age");return new Patient(r.getInt("id"),r.getString("patient_number"),r.getString("full_name"),r.getString("phone"),r.wasNull()?null:a,r.getString("sex"),r.getString("allergies"),r.getString("notes"));}
}