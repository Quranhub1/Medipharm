package medipharm.security;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.SecureRandom;
import java.util.Base64;

public final class PasswordHasher {
    private static final int ITERATIONS=210_000;
    private PasswordHasher(){}
    public static String newSalt(){byte[] b=new byte[16];new SecureRandom().nextBytes(b);return Base64.getEncoder().encodeToString(b);}
    public static String hash(String password,String salt){
        try {
            PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),Base64.getDecoder().decode(salt),ITERATIONS,256);
            byte[] result=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            spec.clearPassword();return Base64.getEncoder().encodeToString(result);
        } catch(Exception e){throw new IllegalStateException("Password hashing is unavailable",e);}
    }
    public static boolean verify(String password,String salt,String expected){
        if(password==null||salt==null||expected==null)return false;
        return java.security.MessageDigest.isEqual(hash(password,salt).getBytes(java.nio.charset.StandardCharsets.UTF_8),expected.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}