package local.opencode.mobilelite;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.webkit.ClientCertRequest;

import org.json.JSONObject;

import javax.security.auth.x500.X500Principal;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;

final class PhoneKey {
    private static final String ALIAS = "opencode-metered-phone-v1";

    private PhoneKey() {}

    private static KeyStore keyStore() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }

    static synchronized byte[] publicCertificate() throws Exception {
        KeyStore store = keyStore();
        if (!store.containsAlias(ALIAS)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setCertificateSubject(new X500Principal("CN=OpenCode Mobile"))
                    .build());
            generator.generateKeyPair();
        }
        return store.getCertificate(ALIAS).getEncoded();
    }

    static String requestEnrollment(String url) throws Exception {
        if (!Links.isEnrollmentLink(url)) throw new IllegalArgumentException();
        byte[] cert = publicCertificate();
        byte[] request = new JSONObject().put("certificate", Base64.encodeToString(cert, Base64.NO_WRAP))
                .toString().getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection(java.net.Proxy.NO_PROXY);
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(12000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setFixedLengthStreamingMode(request.length);
            connection.setDoOutput(true);
            try (OutputStream output = connection.getOutputStream()) { output.write(request); }
            if (connection.getResponseCode() != 202) throw new IllegalStateException("Enrollment is not accepting requests");
            try (InputStream response = connection.getInputStream(); ByteArrayOutputStream data = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[128];
                for (int count; (count = response.read(chunk)) != -1;) {
                    if (data.size() + count > 256) throw new IllegalArgumentException("Unexpected enrollment response");
                    data.write(chunk, 0, count);
                }
                String code = new JSONObject(data.toString("UTF-8")).getString("code");
                if (!code.matches("[A-F0-9]{12}")) throw new IllegalArgumentException("Invalid confirmation code");
                return code;
            }
        } finally {
            connection.disconnect();
        }
    }

    static void respond(ClientCertRequest request, String origin) {
        if (origin != null && Links.isMeterOrigin(origin)
                && origin.equals("https://" + request.getHost()) && request.getPort() == 443) {
            try {
                KeyStore store = keyStore();
                PrivateKey key = (PrivateKey) store.getKey(ALIAS, null);
                X509Certificate cert = (X509Certificate) store.getCertificate(ALIAS);
                if (key != null && cert != null) {
                    request.proceed(key, new X509Certificate[]{cert});
                    return;
                }
            } catch (Exception ignored) { }
        }
        request.ignore();
    }
}
