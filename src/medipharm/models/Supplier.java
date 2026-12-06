package medipharm.models;
public class Supplier {
    private final int id; private final String name; private final String phone;
    public Supplier(int id,String name,String phone){this.id=id;this.name=name;this.phone=phone;}
    public int getId(){return id;} public String getName(){return name;} public String getPhone(){return phone;}
    @Override public String toString(){return name+(phone==null||phone.isBlank()?"":" — "+phone);}
}
