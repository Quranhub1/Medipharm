package medipharm.security;

import com.github.javakeyring.Keyring;
import com.github.javakeyring.KeyringStorageType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledOnOs(OS.WINDOWS)
class WindowsCredentialStoreTest {
    @Test
    void storesAndRetrievesDatabaseKeyThroughWindowsCredentialManager() throws Exception {
        String service = "MEDIPHARM-CI-" + UUID.randomUUID();
        String account = "sqlcipher-key-test";
        String secret = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

        try (Keyring keyring = Keyring.create()) {
            assertEquals(KeyringStorageType.WINDOWS_CREDENTIAL_STORE, keyring.getKeyringStorageType());
            try {
                keyring.setPassword(service, account, secret);
                assertEquals(secret, keyring.getPassword(service, account));
            } finally {
                keyring.deletePassword(service, account);
            }
        }
    }
}
