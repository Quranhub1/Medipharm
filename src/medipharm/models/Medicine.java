package medipharm.models;

public class Medicine {
    private int id;
    private String name,strength,voucher,batch,expiry,entryDate,barcode,category,dosageForm;
    private double price,costPrice;
    private int stock;
    public Medicine(){}
    public Medicine(int id,String name,String strength,double price,int stock,String voucher,String batch,String expiry,String entryDate){this(id,name,strength,price,stock,voucher,batch,expiry,entryDate,null,null,0,null);}
    public Medicine(int id,String name,String strength,double price,int stock,String voucher,String batch,String expiry,String entryDate,String barcode,String category,double costPrice){this(id,name,strength,price,stock,voucher,batch,expiry,entryDate,barcode,category,costPrice,null);}
    public Medicine(int id,String name,String strength,double price,int stock,String voucher,String batch,String expiry,String entryDate,String barcode,String category,double costPrice,String dosageForm){this.id=id;this.name=name;this.strength=strength;this.price=price;this.stock=stock;this.voucher=voucher;this.batch=batch;this.expiry=expiry;this.entryDate=entryDate;this.barcode=barcode;this.category=category;this.costPrice=costPrice;this.dosageForm=dosageForm;}
    public int getId(){return id;} public void setId(int v){id=v;}
    public String getName(){return name;} public void setName(String v){name=v;}
    public String getStrength(){return strength;} public void setStrength(String v){strength=v;}
    public double getPrice(){return price;} public void setPrice(double v){price=v;}
    public int getStock(){return stock;} public void setStock(int v){stock=v;}
    public String getVoucher(){return voucher;} public void setVoucher(String v){voucher=v;}
    public String getBatch(){return batch;} public void setBatch(String v){batch=v;}
    public String getExpiry(){return expiry;} public void setExpiry(String v){expiry=v;}
    public String getEntryDate(){return entryDate;} public void setEntryDate(String v){entryDate=v;}
    public String getBarcode(){return barcode;} public void setBarcode(String v){barcode=v;}
    public String getCategory(){return category;} public void setCategory(String v){category=v;}
    public double getCostPrice(){return costPrice;} public void setCostPrice(double v){costPrice=v;}
    public String getDosageForm(){return dosageForm;} public void setDosageForm(String v){dosageForm=v;}
    @Override public String toString(){
        StringBuilder label=new StringBuilder(name==null||name.isBlank()?"Unspecified medicine":name);
        if(strength!=null&&!strength.isBlank())label.append(" ").append(strength);
        if(dosageForm!=null&&!dosageForm.isBlank())label.append(" · ").append(dosageForm);
        if(batch!=null&&!batch.isBlank())label.append(" · Batch ").append(batch);
        label.append(" · Stock ").append(stock);
        return label.toString();
    }
}
