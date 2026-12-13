package cn.qixin.sync;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class SavedSession {
    private final String alias;
    private final SharedPreferences preferences;

    SavedSession(SharedPreferences preferences) { this(preferences, "qixin-cloud-session"); }

    SavedSession(SharedPreferences preferences, String alias) {
        this.preferences = preferences;
        this.alias = alias;
    }

    private SecretKey key(boolean create) throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        SecretKey stored = (SecretKey) keys.getKey(alias, null);
        if (stored != null || !create) return stored;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    private static byte[] identity(String origin, String user) {
        return (origin + "\n" + user).getBytes(StandardCharsets.UTF_8);
    }

    void save(String origin, String user, String token) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        cipher.updateAAD(identity(origin, user));
        preferences.edit().putString("origin", origin).putString("cloud-user", user)
                .putString("cloud-session", Base64.encodeToString(cipher.doFinal(token.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP))
                .putString("cloud-iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)).apply();
    }

    String load(String origin, String user) throws Exception {
        String encrypted = preferences.getString("cloud-session", "");
        if (encrypted.isEmpty()) return "";
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(false),
                new GCMParameterSpec(128, Base64.decode(preferences.getString("cloud-iv", ""), Base64.NO_WRAP)));
        cipher.updateAAD(identity(origin, user));
        return new String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }

    void clear() {
        preferences.edit().remove("cloud-session").remove("cloud-iv").remove("cloud-user").apply();
    }
}
