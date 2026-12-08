package medipharm.database;

import medipharm.config.Database;
import medipharm.models.Patient;
import java.sql.*;
import java.util.*;

public final class PatientDAO {
    private PatientDAO() {}

    public static List<Patient> search(String term) throws SQLException {
        String query = "%" + (term == null ? "" : term.trim()) + "%";
        List<Patient> patients = new ArrayList<>();
        try (Connection connection = Database.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT * FROM patients WHERE full_name LIKE ? OR patient_number LIKE ? OR phone LIKE ? ORDER BY full_name")) {
            statement.setString(1, query);
            statement.setString(2, query);
            statement.setString(3, query);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    int age = result.getInt("age");
                    Integer patientAge = result.wasNull() ? null : age;
                    patients.add(new Patient(result.getInt("id"), result.getString("patient_number"),
                            result.getString("full_name"), result.getString("phone"), patientAge,
                            result.getString("sex"), result.getString("allergies"), result.getString("notes")));
                }
            }
        }
        return patients;
    }

    public static void add(Patient patient) throws SQLException {
        String fullName = patient == null || patient.getFullName() == null
                ? "" : patient.getFullName().trim();
        if (fullName.isEmpty()) {
            throw new IllegalArgumentException("Patient name is required.");
        }
        try (Connection connection = Database.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO patients(patient_number,full_name,phone,age,sex,allergies,notes) VALUES(?,?,?,?,?,?,?)")) {
            statement.setString(1, patient.getPatientNumber());
            statement.setString(2, fullName);
            statement.setString(3, patient.getPhone());
            if (patient.getAge() == null) statement.setNull(4, Types.INTEGER);
            else statement.setInt(4, patient.getAge());
            statement.setString(5, patient.getSex());
            statement.setString(6, patient.getAllergies());
            statement.setString(7, patient.getNotes());
            statement.executeUpdate();
        }
    }

    public static List<String> dispensingHistory(int patientId) throws SQLException {
        List<String> rows = new ArrayList<>();
        String sql = "SELECT d.dispensed_at,m.name,d.quantity,d.total,d.dispensed_by FROM dispensing d "
                + "JOIN medicines m ON m.id=d.medicine_id WHERE d.patient_id=? ORDER BY d.dispensed_at DESC";
        try (Connection connection = Database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, patientId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(result.getString(1) + " | " + result.getString(2) + " | Qty "
                            + result.getInt(3) + " | "
                            + String.format(Locale.ROOT, "%.2f", result.getDouble(4))
                            + " | " + result.getString(5));
                }
            }
        }
        return rows;
    }
}
