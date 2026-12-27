package local.opencode.mobilelite;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

final class Links {
    static final String USB_ORIGIN = "http://127.0.0.1:28894";
    private Links() {}

    static String origin(String value) {
        if (value == null) return null;
        try {
            URI uri = new URI(value);
            if ("http".equals(uri.getScheme()) && "127.0.0.1:28894".equals(uri.getRawAuthority())) return USB_ORIGIN;
            String host = uri.getHost();
            int port = uri.getPort();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getRawUserInfo() != null
                    || port == 0 || port > 65535) return null;
            if (!uri.getRawAuthority().equalsIgnoreCase(host + (port == -1 ? "" : ":" + port))) return null;
            return "https://" + host.toLowerCase(Locale.ROOT) + (port == -1 || port == 443 ? "" : ":" + port);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean isPairingLink(String value) {
        if (origin(value) == null) return false;
        URI uri = URI.create(value);
        return uri.getRawPath().matches("/auth/connect/[A-Za-z0-9._~%+=@:-]+") && uri.getRawFragment() == null;
    }

    static boolean isQrPairingLink(String value) {
        if (value == null || value.length() > 512 || !isPairingLink(value)) return false;
        String server = origin(value);
        return isMeterOrigin(server)
                && value.startsWith(server + "/auth/connect/") && URI.create(value).getRawQuery() == null;
    }

    static boolean isMeterOrigin(String value) {
        return value != null && value.matches("https://[a-f0-9]{16}\\.[a-z0-9-]+\\.opentunnel\\.xyz");
    }

    static boolean isEnrollmentLink(String value) {
        if (value == null || value.length() > 160) return false;
        String server = origin(value);
        return isMeterOrigin(server) && value.equals(server + "/device-enroll");
    }
}
