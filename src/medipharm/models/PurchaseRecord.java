package medipharm.models;
public class PurchaseRecord {
    private final String date,invoice,supplier,medicine,receivedBy; private final int quantity; private final double unitCost,total;
    public PurchaseRecord(String date,String invoice,String supplier,String medicine,int quantity,double unitCost,String receivedBy){this.date=date;this.invoice=invoice;this.supplier=supplier;this.medicine=medicine;this.quantity=quantity;this.unitCost=unitCost;this.total=quantity*unitCost;this.receivedBy=receivedBy;}
    public String getDate(){return date;} public String getInvoice(){return invoice;} public String getSupplier(){return supplier;} public String getMedicine(){return medicine;} public int getQuantity(){return quantity;} public double getUnitCost(){return unitCost;} public double getTotal(){return total;} public String getReceivedBy(){return receivedBy;}
}
