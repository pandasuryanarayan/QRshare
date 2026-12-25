package com.wchung.qrshare;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.NotFoundException;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Camera-based QR reader built on CameraX and ZXing, with no Play Services. */
public class ScanActivity extends AppCompatActivity {

    public static final String EXTRA_RESULT = "scan_result";
    public static final String EXTRA_RETURN = "return_result";

    private static final long RETRY_MS = 220L;

    private PreviewView previewView;
    private TextView hintView;
    private View reticleBox;
    private View scanBeam;
    private View torchButton;
    private ObjectAnimator beamAnimator;
    private ExecutorService cameraExecutor;
    private QRCodeReader reader;
    private Map<DecodeHintType, Object> decodeHints;
    private Camera camera;

    private volatile boolean delivering;
    private long lastAttempt;
    private boolean torchOn;
    private boolean returnResult;
    private boolean keepingOpen;
    private byte[] pendingSaveBytes;

    private ActivityResultLauncher<String> permissionLauncher;
    private ActivityResultLauncher<String> imageLauncher;
    private ActivityResultLauncher<Intent> createFileLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiMotion.configureCloseTransition(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_scan);

        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }

        returnResult = getIntent().getBooleanExtra(EXTRA_RETURN, false);
        previewView = findViewById(R.id.preview);
        hintView = findViewById(R.id.tv_scan_hint);
        reticleBox = findViewById(R.id.scan_reticle_box);
        scanBeam = findViewById(R.id.scan_beam);
        View controls = findViewById(R.id.scan_controls);
        applyInsets(hintView, controls);

        decodeHints = QrEngine.decodeHints();
        reader = new QRCodeReader();
        cameraExecutor = Executors.newSingleThreadExecutor();

        permissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        startCamera();
                    } else {
                        // Keep the screen open so users can still decode from an image.
                        hintView.setText(R.string.scan_permission_needed);
                        toast(getString(R.string.scan_permission_needed));
                    }
                });

        imageLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri != null) {
                        decodeFromImage(uri);
                    }
                });

        createFileLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    byte[] bytes = pendingSaveBytes;
                    pendingSaveBytes = null;
                    if (result.getResultCode() == RESULT_OK && result.getData() != null
                            && result.getData().getData() != null && bytes != null) {
                        writeDocument(result.getData().getData(), bytes);
                    }
                    finish();
                });

        torchButton = findViewById(R.id.btn_torch);
        View gallery = findViewById(R.id.btn_gallery);
        View close = findViewById(R.id.btn_close);

        torchButton.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            toggleTorch();
        });
        gallery.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            imageLauncher.launch("image/*");
        });
        close.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            finish();
        });

        UiMotion.fadeInUp(hintView, 60L, 12f);
        UiMotion.fadeInUp(controls, 80L, 18f);
        reticleBox.post(this::startBeam);

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void startBeam() {
        if (reticleBox == null || scanBeam == null || isFinishing() || isDestroyed()) {
            return;
        }
        int travel = reticleBox.getHeight() - scanBeam.getHeight()
                - ((ViewGroup.MarginLayoutParams) scanBeam.getLayoutParams()).topMargin * 2;
        if (travel <= 0) {
            return;
        }
        if (beamAnimator != null) {
            beamAnimator.cancel();
        }
        beamAnimator = ObjectAnimator.ofFloat(scanBeam, View.TRANSLATION_Y, 0f, travel);
        beamAnimator.setDuration(1700L);
        beamAnimator.setRepeatMode(ValueAnimator.REVERSE);
        beamAnimator.setRepeatCount(ValueAnimator.INFINITE);
        beamAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        beamAnimator.start();
    }

    private void stopBeam() {
        if (beamAnimator != null) {
            beamAnimator.cancel();
            beamAnimator = null;
        }
    }

    private void applyInsets(View topView, View bottomView) {
        final int baseTop = ((ViewGroup.MarginLayoutParams) topView.getLayoutParams()).topMargin;
        final int baseBottom =
                ((ViewGroup.MarginLayoutParams) bottomView.getLayoutParams()).bottomMargin;

        ViewCompat.setOnApplyWindowInsetsListener(topView, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            lp.topMargin = baseTop + insets.top;
            lp.leftMargin = insets.left;
            lp.rightMargin = insets.right;
            v.setLayoutParams(lp);
            return windowInsets;
        });

        ViewCompat.setOnApplyWindowInsetsListener(bottomView, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            lp.bottomMargin = baseBottom + insets.bottom;
            lp.leftMargin = insets.left;
            lp.rightMargin = insets.right;
            v.setLayoutParams(lp);
            return windowInsets;
        });
    }

    @Override
    protected void onDestroy() {
        stopBeam();
        super.onDestroy();
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
        }
    }

    @Override
    public void finish() {
        super.finish();
        UiMotion.applyFinishTransition(this);
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            try {
                ProcessCameraProvider provider = future.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                @SuppressWarnings("deprecation")
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setTargetResolution(new Size(1280, 720))
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                analysis.setAnalyzer(cameraExecutor, this::analyze);

                provider.unbindAll();
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                        preview, analysis);
                hintView.setText(R.string.scan_hint);
            } catch (Exception e) {
                hintView.setText(R.string.scan_camera_unavailable);
                toast(getString(R.string.scan_camera_unavailable));
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void toggleTorch() {
        if (camera == null || !camera.getCameraInfo().hasFlashUnit()) {
            toast(getString(R.string.torch_unavailable));
            return;
        }
        torchOn = !torchOn;
        camera.getCameraControl().enableTorch(torchOn);
        torchButton.setBackgroundResource(
                torchOn ? R.drawable.scan_btn_active_bg : R.drawable.scan_btn_bg);
    }

    private void analyze(@NonNull ImageProxy image) {
        long now = System.currentTimeMillis();
        if (delivering || now - lastAttempt < RETRY_MS) {
            image.close();
            return;
        }
        lastAttempt = now;
        try {
            int width = image.getWidth();
            int height = image.getHeight();
            byte[] luma = toLuma(image, width, height);
            if (luma == null) {
                return;
            }

            // QR codes are omnidirectional, so no PlanarYUV rotation is needed
            // (and PlanarYUVLuminanceSource does not support rotateCounterClockwise()).
            LuminanceSource source =
                    new PlanarYUVLuminanceSource(luma, width, height, 0, 0, width, height, false);
            String text = QrEngine.decode(source, reader, decodeHints);
            if (text != null && !delivering) {
                delivering = true;
                deliver(text);
            }
        } catch (NotFoundException | ArrayIndexOutOfBoundsException e) {
            // No code in this frame; keep scanning.
        } catch (Exception e) {
            // A single bad frame must never kill the analysis pipeline.
        } finally {
            image.close();
        }
    }

    private byte[] toLuma(ImageProxy image, int width, int height) {
        try {
            ImageProxy.PlaneProxy plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer().duplicate();
            int rowStride = plane.getRowStride();
            int pixelStride = plane.getPixelStride();
            int limit = buffer.limit();
            byte[] out = new byte[width * height];

            if (pixelStride == 1 && rowStride == width && limit >= out.length) {
                buffer.position(0);
                buffer.get(out, 0, out.length);
                return out;
            }

            byte[] row = new byte[Math.max(rowStride, width)];
            int pos = 0;
            for (int y = 0; y < height; y++) {
                int start = y * rowStride;
                if (start >= limit) {
                    break;
                }
                int len = Math.min(rowStride, limit - start);
                buffer.position(start);
                buffer.get(row, 0, len);
                for (int x = 0; x < width; x++) {
                    int index = x * pixelStride;
                    if (index < len) {
                        out[pos + x] = row[index];
                    }
                }
                pos += width;
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private void decodeFromImage(Uri uri) {
        if (cameraExecutor == null || cameraExecutor.isShutdown()) {
            return;
        }
        final Context appContext = getApplicationContext();
        try {
            cameraExecutor.execute(() -> {
                try {
                    String text = QrEngine.decodeUri(appContext, uri);
                    delivering = true;
                    deliver(text);
                } catch (NotFoundException e) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            toast(getString(R.string.scan_no_code));
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            toast(getString(R.string.unreadable_data));
                        }
                    });
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Activity is shutting down.
        }
    }

    private void deliver(String text) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            stopBeam();
            UiMotion.tapPulse(reticleBox);
            vibrate();
            if (returnResult) {
                Intent data = new Intent();
                data.putExtra(EXTRA_RESULT, text);
                setResult(RESULT_OK, data);
                finish();
            } else {
                HistoryStore.add(this, text, Payloads.schemeOf(text));
                QrWidget.refresh(this);
                showResultDialog(text);
            }
        });
    }

    private void showResultDialog(String text) {
        String preview = text.length() > 400 ? text.substring(0, 400) + "…" : text;
        keepingOpen = false;
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.scan_result_title)
                .setMessage(preview)
                .setPositiveButton(R.string.menu_copy, (dialog, which) -> copy(text))
                .setNegativeButton(R.string.scan_close, (dialog, which) -> finish());

        if (IntentUtil.isFilePayload(text)) {
            builder.setNeutralButton(R.string.scan_result_save_file,
                    (dialog, which) -> saveFile(text));
        } else {
            String action = PayloadActions.label(this, text);
            if (action != null) {
                builder.setNeutralButton(action,
                        (dialog, which) -> PayloadActions.perform(this, text));
            }
        }

        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(d -> {
            if (!keepingOpen && !isFinishing()) {
                finish();
            }
        });
        dialog.show();
    }

    private void copy(String text) {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(
                    ClipData.newPlainText(getString(R.string.app_name), text));
            toast(getString(R.string.copied));
        }
    }

    private void saveFile(String payload) {
        byte[] bytes = IntentUtil.unpackFile(payload);
        String mime = IntentUtil.mimeOfFilePayload(payload);
        if (bytes == null) {
            toast(getString(R.string.file_save_failed));
            return;
        }
        String fileName = "qrshare_" + System.currentTimeMillis() + IntentUtil.extensionFor(mime);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            boolean saved = PayloadActions.saveToDownloads(this, bytes, fileName, mime);
            toast(getString(saved ? R.string.file_saved_downloads : R.string.file_save_failed));
            return;
        }
        pendingSaveBytes = bytes;
        keepingOpen = true;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        try {
            createFileLauncher.launch(intent);
        } catch (Exception e) {
            pendingSaveBytes = null;
            keepingOpen = false;
            toast(getString(R.string.file_save_failed));
        }
    }

    private void writeDocument(Uri uri, byte[] bytes) {
        try {
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) {
                toast(getString(R.string.file_save_failed));
                return;
            }
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
            toast(getString(R.string.file_saved));
        } catch (IOException | SecurityException e) {
            toast(getString(R.string.file_save_failed));
        }
    }

    private void vibrate() {
        try {
            Vibrator vibrator = getVibrator();
            if (vibrator == null || !vibrator.hasVibrator()) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(40,
                        VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrateLegacy(vibrator);
            }
        } catch (Exception ignored) {
            // Haptics are a nicety, not a requirement.
        }
    }

    @SuppressWarnings("deprecation")
    private Vibrator getVibrator() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager manager =
                    (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return manager == null ? null : manager.getDefaultVibrator();
        }
        return (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
    }

    @SuppressWarnings("deprecation")
    private void vibrateLegacy(Vibrator vibrator) {
        vibrator.vibrate(40);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
