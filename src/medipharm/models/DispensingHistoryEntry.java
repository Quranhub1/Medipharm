package medipharm.models;

/** Read-only row displayed in the dispensing history table. */
public record DispensingHistoryEntry(
        long id,
        String dispensedAt,
        String patientNumber,
        String patientName,
        String patientPhone,
        String patientAge,
        String patientSex,
        String medicine,
        String batch,
        int quantity,
        String total,
        String dispensedBy,
        String prescriptionRef,
        String diagnosis
) {
    public String getTransactionId() { return "#" + id; }
    public String getDispensedAt() { return value(dispensedAt); }
    public String getPatientNumber() { return value(patientNumber); }
    public String getPatientName() { return value(patientName); }
    public String getPatientPhone() { return value(patientPhone); }
    public String getPatientAge() { return value(patientAge); }
    public String getPatientSex() { return value(patientSex); }
    public String getMedicine() { return value(medicine); }
    public String getBatch() { return value(batch); }
    public String getQuantity() { return Integer.toString(quantity); }
    public String getTotal() { return value(total); }
    public String getDispensedBy() { return value(dispensedBy); }
    public String getPrescriptionRef() { return value(prescriptionRef); }
    public String getDiagnosis() { return value(diagnosis); }

    private static String value(String text) {
        return text == null || text.isBlank() ? "—" : text;
    }
}
