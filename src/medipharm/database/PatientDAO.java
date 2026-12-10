package medipharm.database;

import medipharm.config.Database;
import medipharm.models.Patient;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PatientDAO {
    private PatientDAO() {}

    private static final String SELECT = "SELECT id,patient_number,full_name,phone,age,sex,allergies,notes FROM patients";

    public static List<Patient> search(String term) throws SQLException {
        try (Connection connection = Database.getConnection()) {
            return search(connection, term);
        }
    }

    public static List<Patient> search(Connection connection, String term) throws SQLException {
        String query = "%" + (term == null ? "" : term.trim()) + "%";
        List<Patient> patients = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                SELECT + " WHERE full_name LIKE ? OR patient_number LIKE ? OR phone LIKE ? ORDER BY full_name COLLATE NOCASE,id")) {
            statement.setString(1, query);
            statement.setString(2, query);
            statement.setString(3, query);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) patients.add(map(result));
            }
        }
        return patients;
    }

    public static List<Patient> searchPage(String term, int pageSize, long offset) throws SQLException {
        if (pageSize < 1 || offset < 0) throw new IllegalArgumentException("Invalid patient page request.");
        String query = "%" + (term == null ? "" : term.trim()) + "%";
        List<Patient> patients = new ArrayList<>();
        String sql = SELECT + " WHERE full_name LIKE ? OR patient_number LIKE ? OR phone LIKE ? "
                + "ORDER BY full_name COLLATE NOCASE,id LIMIT ? OFFSET ?";
        try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, query);p.setString(2, query);p.setString(3, query);
            p.setInt(4, pageSize);p.setLong(5, offset);
            try (ResultSet r = p.executeQuery()) { while (r.next()) patients.add(map(r)); }
        }
        return patients;
    }

    public static long countMatching(String term) throws SQLException {
        String query = "%" + (term == null ? "" : term.trim()) + "%";
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                     "SELECT COUNT(*) FROM patients WHERE full_name LIKE ? OR patient_number LIKE ? OR phone LIKE ?")) {
            p.setString(1, query);p.setString(2, query);p.setString(3, query);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getLong(1) : 0L; }
        }
    }

    /** Returns every matching patient. No record-count cap or SQL LIMIT is applied. */
    public static List<Patient> all() throws SQLException { return search(""); }

    public static long count() throws SQLException {
        try (Connection c = Database.getConnection();
             Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT COUNT(*) FROM patients")) {
            return r.next() ? r.getLong(1) : 0L;
        }
    }

    public static void add(Patient patient) throws SQLException {
        try (Connection connection = Database.getConnection()) {
            add(connection, patient);
        }
    }

    public static void add(Connection connection, Patient patient) throws SQLException {
        String fullName = patient == null || patient.getFullName() == null ? "" : patient.getFullName().trim();
        if (fullName.isEmpty()) throw new IllegalArgumentException("Patient name is required.");
        if (patient.getAge() != null && (patient.getAge() < 0 || patient.getAge() > 130))
            throw new IllegalArgumentException("Enter a valid age between 0 and 130.");

        String sql = "INSERT INTO patients(patient_number,full_name,phone,age,sex,allergies,notes) VALUES(?,?,?,?,?,?,?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, blank(patient.getPatientNumber()));
            statement.setString(2, fullName);
            statement.setString(3, blank(patient.getPhone()));
            if (patient.getAge() == null) statement.setNull(4, Types.INTEGER);
            else statement.setInt(4, patient.getAge());
            statement.setString(5, blank(patient.getSex()));
            statement.setString(6, blank(patient.getAllergies()));
            statement.setString(7, blank(patient.getNotes()));
            statement.executeUpdate();
        }
    }

    /** Inserts a patient inside the caller's transaction and returns the generated identifier. */
    public static long addReturningId(Connection connection, Patient patient) throws SQLException {
        String fullName = patient == null || patient.getFullName() == null ? "" : patient.getFullName().trim();
        if (fullName.isEmpty()) throw new IllegalArgumentException("Patient name is required.");
        if (patient.getAge() != null && (patient.getAge() < 0 || patient.getAge() > 130))
            throw new IllegalArgumentException("Enter a valid age between 0 and 130.");
        String sql = "INSERT INTO patients(patient_number,full_name,phone,age,sex,allergies,notes) VALUES(?,?,?,?,?,?,?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, blank(patient.getPatientNumber()));
            statement.setString(2, fullName);
            statement.setString(3, blank(patient.getPhone()));
            if (patient.getAge() == null) statement.setNull(4, Types.INTEGER);
            else statement.setInt(4, patient.getAge());
            statement.setString(5, blank(patient.getSex()));
            statement.setString(6, blank(patient.getAllergies()));
            statement.setString(7, blank(patient.getNotes()));
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Patient record was not created.");
                return keys.getLong(1);
            }
        }
    }

    public static List<String> dispensingHistory(long patientId) throws SQLException {
        List<String> rows = new ArrayList<>();
        String sql = "SELECT datetime(d.dispensed_at,'localtime'),m.name,d.quantity,d.total_cents,d.dispensed_by FROM dispensing d "
                + "JOIN medicines m ON m.id=d.medicine_id WHERE d.patient_id=? ORDER BY d.dispensed_at DESC,d.id DESC";
        try (Connection connection = Database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, patientId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) rows.add(result.getString(1) + " | " + result.getString(2) + " | Qty "
                        + result.getInt(3) + " | " + String.format(Locale.ROOT, "%.2f", medipharm.util.Money.fromMinorUnits(result.getLong(4)))
                        + " | " + result.getString(5));
            }
        }
        return rows;
    }

    private static Patient map(ResultSet result) throws SQLException {
        int age = result.getInt("age");
        Integer patientAge = result.wasNull() ? null : age;
        return new Patient(result.getLong("id"), result.getString("patient_number"),
                result.getString("full_name"), result.getString("phone"), patientAge,
                result.getString("sex"), result.getString("allergies"), result.getString("notes"));
    }

    private static String blank(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
