package medipharm.services;

import medipharm.database.PatientDAO;
import medipharm.models.Patient;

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

    /** Immutable patient-list projection that excludes free-text clinical notes and allergy details. */
    public static List<medipharm.models.view.PatientView> patientViews() throws SQLException {
        return allPatients().stream().map(patient -> new medipharm.models.view.PatientView(
                patient.getId(), patient.getPatientNumber(), patient.getFullName(), patient.getPhone(),
                patient.getAge(), patient.getSex())).toList();
    }

    public static List<Patient> searchPage(String query, int pageSize, long offset) throws SQLException {
        return PatientDAO.searchPage(query, pageSize, offset);
    }

    /** Paged, immutable patient-list projection for JavaFX table consumers. */
    public static List<medipharm.models.view.PatientView> searchPageViews(String query, int pageSize, long offset)
            throws SQLException {
        return PatientDAO.searchPage(query, pageSize, offset).stream()
                .map(patient -> new medipharm.models.view.PatientView(patient.getId(), patient.getPatientNumber(),
                        patient.getFullName(), patient.getPhone(), patient.getAge(), patient.getSex()))
                .toList();
    }

    public static long countMatching(String query) throws SQLException {
        return PatientDAO.countMatching(query);
    }

    public static long patientCount() throws SQLException {
        return PatientDAO.count();
    }

    public static void register(Patient patient) throws SQLException {
        validate(patient);
        TransactionManager.run(connection -> { PatientDAO.add(connection, patient); return null; });
    }

    /** Typed alternative for UI/API callers that need validation-vs-system error handling. */
    public static ServiceResult<Void> registerResult(Patient patient) {
        return ServiceResult.capture(() -> {
            register(patient);
            return null;
        });
    }

    public static void registerFromForm(String patientNumber,String fullName,String phone,String ageText,
                                        String sex,String allergies,String notes) throws SQLException {
        Integer age=null;
        if(ageText!=null&&!ageText.isBlank()){
            try{age=Integer.valueOf(ageText.trim());}
            catch(NumberFormatException error){throw new IllegalArgumentException("Age must be a whole number.");}
        }
        Patient patient=new Patient(0L,blank(patientNumber),fullName==null?null:fullName.trim(),
                blank(phone),age,blank(sex),blank(allergies),blank(notes));
        register(patient);
    }

    /** Typed form-boundary outcome for patient registration. */
    public static ServiceResult<Void> registerFromFormResult(String patientNumber,String fullName,String phone,
                                        String ageText,String sex,String allergies,String notes) {
        return ServiceResult.capture(() -> {
            registerFromForm(patientNumber,fullName,phone,ageText,sex,allergies,notes);
            return null;
        });
    }

    public static List<String> dispensingHistory(long patientId) throws SQLException {
        if (patientId <= 0) throw new IllegalArgumentException("A valid patient must be selected.");
        return PatientDAO.dispensingHistory(patientId);
    }

    private static String blank(String value){return value==null||value.isBlank()?null:value.trim();}

    private static void validate(Patient patient) {
        if (patient == null || patient.getFullName() == null || patient.getFullName().isBlank())
            throw new IllegalArgumentException("Patient name is required.");
        if (patient.getAge() != null && (patient.getAge() < 0 || patient.getAge() > 130))
            throw new IllegalArgumentException("Enter a valid age between 0 and 130.");
    }
}
