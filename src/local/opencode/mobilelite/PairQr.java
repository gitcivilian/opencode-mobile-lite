package local.opencode.mobilelite;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

final class PairQr {
    private final QRCodeReader reader = new QRCodeReader();

    String decode(byte[] frame, int width, int height) {
        if (frame == null || width <= 0 || height <= 0 || frame.length / width < height) return null;
        PlanarYUVLuminanceSource image = new PlanarYUVLuminanceSource(frame, width, height, 0, 0, width, height, false);
        try {
            return reader.decode(new BinaryBitmap(new HybridBinarizer(image))).getText();
        } catch (ReaderException e) {
            return null;
        }
    }
}
