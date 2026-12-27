package local.opencode.mobilelite;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

final class PairQrTest {
    private static final String LINK = "https://0123456789abcdef.identity.opentunnel.xyz/auth/connect/test-code_123";

    public static void main(String[] args) throws Exception {
        BitMatrix code;
        if (args.length == 0) code = new QRCodeWriter().encode(LINK, BarcodeFormat.QR_CODE, 252, 252);
        else {
            List<String> rows = new BufferedReader(new InputStreamReader(System.in)).lines().collect(Collectors.toList());
            if (rows.size() < 21 || rows.stream().anyMatch(row -> row.length() != rows.size() || !row.matches("[01]+"))) {
                throw new AssertionError("Invalid Windows QR matrix");
            }
            int side = (rows.size() + 8) * 5;
            code = new BitMatrix(side);
            for (int y = 0; y < rows.size(); y++) for (int x = 0; x < rows.size(); x++) {
                if (rows.get(y).charAt(x) == '1') code.setRegion((x + 4) * 5, (y + 4) * 5, 5, 5);
            }
        }
        PairQr reader = new PairQr();
        int width = 640, height = 480;
        byte[] frame = new byte[width * height * 3 / 2];
        for (int turn = 0; turn < 4; turn++) {
            Arrays.fill(frame, (byte) 255);
            int size = code.getWidth();
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                if (code.get(x, y)) frame[(y + (height - size) / 2) * width + x + (width - size) / 2] = 0;
            }
            if (!LINK.equals(reader.decode(frame, width, height))) throw new AssertionError("Cannot scan QR rotation " + turn);
            code.rotate90();
        }
        Arrays.fill(frame, (byte) 255);
        if (reader.decode(frame, width, height) != null) throw new AssertionError("Spurious QR result");
        System.out.println("PASS: phone QR decoder accepts all four rotations" + (args.length == 0 ? "" : " of the Windows panel's QR"));
    }
}
