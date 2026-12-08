package medipharm.models;

public class SaleLine {
    private final int medicineId;
    private final String medicineName;
    private final String strength;
    private final String batch;
    private final int quantity;
    private final double unitPrice;
    private final Long lineTotalCentsOverride;
    public SaleLine(int medicineId,String medicineName,String strength,String batch,int quantity,double unitPrice){this(medicineId,medicineName,strength,batch,quantity,unitPrice,null);}
    public SaleLine(int medicineId,String medicineName,String strength,String batch,int quantity,double unitPrice,Long lineTotalCentsOverride){this.medicineId=medicineId;this.medicineName=medicineName;this.strength=strength;this.batch=batch;this.quantity=quantity;this.unitPrice=unitPrice;this.lineTotalCentsOverride=lineTotalCentsOverride;}
    public int getMedicineId(){return medicineId;} public String getMedicineName(){return medicineName;} public String getStrength(){return strength;} public String getBatch(){return batch;} public int getQuantity(){return quantity;} public double getUnitPrice(){return unitPrice;} public double getLineTotal(){return lineTotalCentsOverride==null?quantity*unitPrice:medipharm.util.Money.fromMinorUnits(lineTotalCentsOverride);}
}
