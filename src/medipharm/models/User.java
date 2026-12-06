package medipharm.models;

public class User {
    public final int id;
    public final String username;
    public final String role;
    public final boolean active;
    public boolean mustChangePassword;

    public User(int id, String username, String role, boolean active, boolean mustChangePassword) {
        this.id = id;
        this.username = username;
        this.role = role;
        this.active = active;
        this.mustChangePassword = mustChangePassword;
    }
}
