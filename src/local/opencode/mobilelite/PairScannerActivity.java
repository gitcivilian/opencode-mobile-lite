package local.opencode.mobilelite;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class PairScannerActivity extends Activity implements SurfaceHolder.Callback {
    static final String PAIR_LINK = "local.opencode.mobilelite.PAIR_LINK";
    private static final int CAMERA_PERMISSION = 1;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final PairQr decoder = new PairQr();
    private SurfaceHolder surface;
    private TextView guide;
    private Camera camera;
    private boolean resumed;
    private boolean unavailable;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        guide = new TextView(this);
        guide.setTextColor(Color.WHITE);
        guide.setGravity(Gravity.CENTER);
        guide.setTextSize(16);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        guide.setPadding(pad, pad, pad, pad);
        guide.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        guide.setText("Point the rear camera at the QR code in the Windows panel.");
        root.addView(guide, new LinearLayout.LayoutParams(-1, -2));
        SurfaceView preview = new SurfaceView(this);
        preview.getHolder().addCallback(this);
        root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));
        Button cancel = new Button(this);
        cancel.setText("Cancel");
        cancel.setAllCaps(false);
        cancel.setOnClickListener(v -> finish());
        root.addView(cancel, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA)) {
            fallback("No rear camera available.");
        } else if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != CAMERA_PERMISSION) return;
        if (results.length != 0 && results[0] == PackageManager.PERMISSION_GRANTED) startCamera();
        else fallback("Camera permission is off.");
    }

    private void fallback(String message) {
        unavailable = true;
        guide.setText(message + " Go back and paste the pairing link instead.");
    }

    private void startCamera() {
        if (!resumed || unavailable || isFinishing() || surface == null || camera != null
                || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int index;
            int count = Camera.getNumberOfCameras();
            for (index = 0; index < count; index++) {
                Camera.getCameraInfo(index, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) break;
            }
            if (index == count) { fallback("No rear camera available."); return; }
            final Camera current = Camera.open(index);
            camera = current;
            Camera.Parameters params = current.getParameters();
            Camera.Size size = params.getPreviewSize();
            List<Camera.Size> sizes = params.getSupportedPreviewSizes();
            if (sizes != null) for (Camera.Size candidate : sizes) {
                if (Math.abs(candidate.width - 640) + Math.abs(candidate.height - 480)
                        < Math.abs(size.width - 640) + Math.abs(size.height - 480)) size = candidate;
            }
            params.setPreviewSize(size.width, size.height);
            params.setPreviewFormat(ImageFormat.NV21);
            List<String> focus = params.getSupportedFocusModes();
            if (focus != null) {
                if (focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                else if (focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
                else if (focus.contains(Camera.Parameters.FOCUS_MODE_AUTO)) params.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            }
            current.setParameters(params);
            current.setDisplayOrientation((info.orientation - 90 * getWindowManager().getDefaultDisplay().getRotation() + 360) % 360);
            current.setPreviewDisplay(surface);
            current.setErrorCallback((error, selected) -> {
                if (selected == camera) { stopCamera(); fallback("Camera is unavailable."); }
            });
            current.startPreview();
            if (Camera.Parameters.FOCUS_MODE_AUTO.equals(params.getFocusMode())) current.autoFocus(null);
            nextFrame(current, size.width, size.height);
        } catch (IOException | RuntimeException e) {
            stopCamera();
            fallback("Camera is unavailable.");
        }
    }

    private void nextFrame(Camera current, int width, int height) {
        if (current != camera || isFinishing()) return;
        current.setOneShotPreviewCallback((frame, selected) -> {
            if (selected != camera || isFinishing()) return;
            worker.execute(() -> {
                String text = decoder.decode(frame, width, height);
                main.post(() -> {
                    if (current != camera || isFinishing()) return;
                    if (Links.isQrPairingLink(text) || Links.isEnrollmentLink(text)) {
                        stopCamera();
                        setResult(RESULT_OK, new Intent().putExtra(PAIR_LINK, text));
                        finish();
                    } else {
                        if (text != null) guide.setText("Not an OpenCode pairing or enrollment code. Scan the code from the Windows panel.");
                        main.postDelayed(() -> {
                            try { nextFrame(current, width, height); }
                            catch (RuntimeException e) { stopCamera(); fallback("Camera is unavailable."); }
                        }, 150);
                    }
                });
            });
        });
    }

    private void stopCamera() {
        Camera old = camera;
        camera = null;
        if (old != null) {
            try { old.setPreviewCallback(null); old.stopPreview(); }
            catch (RuntimeException ignored) { }
            finally { old.release(); }
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) { surface = holder; startCamera(); }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }
    @Override public void surfaceDestroyed(SurfaceHolder holder) { surface = null; stopCamera(); }
    @Override protected void onResume() { super.onResume(); resumed = true; startCamera(); }
    @Override protected void onPause() { resumed = false; stopCamera(); super.onPause(); }
    @Override protected void onDestroy() {
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
