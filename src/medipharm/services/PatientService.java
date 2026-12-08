package medipharm.services;

import medipharm.config.Database;
import medipharm.database.PatientDAO;
import medipharm.models.Patient;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/** Patient use cases. The registry deliberately has no application-level patient-count limit. */
public final class PatientService {
    private PatientService() {}

    public static List<Patient> search(String query) throws SQLException {
        return PatientDAO.search(query);
    }

    public static List<Patient> allPatients() throws SQLException {
        return PatientDAO.all();
    }

    public static long patientCount() throws SQLException {
        return PatientDAO.count();
    }

    public static void register(Patient patient) throws SQLException {
        validate(patient);
        try (Connection connection = Database.getConnection()) {
            connection.setAutoCommit(false);
            try {
                PatientDAO.add(connection, patient);
                connection.commit();
            } catch (Exception failure) {
                try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                if (failure instanceof SQLException sql) throw sql;
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw new SQLException("Patient registration failed.", failure);
            }
        }
    }

    public static List<String> dispensingHistory(long patientId) throws SQLException {
        if (patientId <= 0) throw new IllegalArgumentException("A valid patient must be selected.");
        return PatientDAO.dispensingHistory(patientId);
    }

    private static void validate(Patient patient) {
        if (patient == null || patient.getFullName() == null || patient.getFullName().isBlank())
            throw new IllegalArgumentException("Patient name is required.");
        if (patient.getAge() != null && (patient.getAge() < 0 || patient.getAge() > 130))
            throw new IllegalArgumentException("Enter a valid age between 0 and 130.");
    }
}
