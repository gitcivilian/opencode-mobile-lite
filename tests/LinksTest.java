package local.opencode.mobilelite;

final class LinksTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("Unexpected link validation result");
    }

    public static void main(String[] args) {
        check(Links.isPairingLink("https://server.example/auth/connect/Abc-123_ABC"));
        check("https://server.example".equals(Links.origin("https://SERVER.example:443/project")));
        check("https://server.example:8443".equals(Links.origin("https://server.example:8443/")));
        check(!Links.isPairingLink("http://server.example/auth/connect/abc"));
        check(Links.isPairingLink(Links.USB_ORIGIN + "/auth/connect/abc"));
        check(!Links.isPairingLink("http://127.0.0.1:8080/auth/connect/abc"));
        check(!Links.isPairingLink("http://127.0.0.1:28894@server.example/auth/connect/abc"));
        check(!Links.isPairingLink("https://server.example@other.example/auth/connect/abc"));
        check(!Links.isPairingLink("https://server.example/auth/connect/abc#fragment"));
        check(!Links.isPairingLink("https://server.example/auth/connect/"));
        check(!Links.isPairingLink("https://server.example/auth/connect/abc/extra"));
        check(!Links.isPairingLink("https://server.example:65536/auth/connect/abc"));
        check(!Links.isPairingLink("https://server.example:0/auth/connect/abc"));
        check(!Links.isPairingLink("intent://server.example/auth/connect/abc"));
        String qr = "https://0123456789abcdef.identity.opentunnel.xyz/auth/connect/test-code_123";
        check(Links.isQrPairingLink(qr));
        check(!Links.isQrPairingLink(qr + "?other=1"));
        check(!Links.isQrPairingLink(qr.replace(".xyz/", ".xyz.example/")));
        check(!Links.isQrPairingLink(qr.replace(".xyz/", ".xyz:8443/")));
        check(!Links.isQrPairingLink(Links.USB_ORIGIN + "/auth/connect/abc"));
        check(!Links.isQrPairingLink(null));
        String enrollment = "https://0123456789abcdef.identity.opentunnel.xyz/device-enroll";
        check(Links.isEnrollmentLink(enrollment));
        check(!Links.isEnrollmentLink(enrollment + "?secret=leak"));
        check(!Links.isEnrollmentLink(enrollment.replace(".xyz/", ".xyz:443/")));
        check(!Links.isEnrollmentLink(enrollment.replace(".xyz/", ".xyz.example/")));
        check(!Links.isEnrollmentLink(qr));
        System.out.println("PASS: pairing links and HTTPS origin checks");
    }
}
