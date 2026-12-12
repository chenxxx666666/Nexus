package com.nexus.start;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 扫码页：Camera2 预览 + ZXing 解码，也支持从相册选图识别。
 * 结果通过 EXTRA_TEXT 回传给调用方。
 */
public class ScanActivity extends Activity implements TextureView.SurfaceTextureListener {

    public static final String EXTRA_TEXT = "scan.text";

    static final int REQ_CAMERA = 21;
    static final int REQ_PICK = 22;
    private static final int MAX_PHOTO_EDGE = 3200;
    private static final int MAX_DECODE_PIXELS = 1280 * 720;

    private TextureView preview;
    private TextView torchBtn;

    // Camera state and callbacks are serialized on the main thread. Frame work never keeps an Image.
    private CameraManager camManager;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private CaptureRequest.Builder requestBuilder;
    private Surface previewSurface;
    private HandlerThread frameThread;
    private Handler frameHandler;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Size previewSize;
    private Size decodeSize;
    private int sensorOrientation;
    private boolean frontFacing;
    private boolean hasFlash;
    private int focusMode = CaptureRequest.CONTROL_AF_MODE_OFF;
    private int openingGeneration = -1;
    private int cameraGeneration;
    private boolean torch;
    private boolean resumed;
    private boolean askedCamera;
    private boolean finished;
    private boolean pickingPhoto;
    private boolean decodingPhoto;

    private final MultiFormatReader zx = new MultiFormatReader();
    private final Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean();
    private long lastDecode; // Only accessed on the frame thread.

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        camManager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        buildHints();
        frameThread = new HandlerThread("nexus-scan-frames");
        frameThread.start();
        frameHandler = new Handler(frameThread.getLooper());
        if (savedInstanceState != null) {
            askedCamera = savedInstanceState.getBoolean("askedCamera");
            pickingPhoto = savedInstanceState.getBoolean("pickingPhoto");
        }
        buildUi();
    }

    void buildHints() {
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        List<BarcodeFormat> formats = new ArrayList<>();
        formats.add(BarcodeFormat.QR_CODE);
        formats.add(BarcodeFormat.DATA_MATRIX);
        formats.add(BarcodeFormat.AZTEC);
        formats.add(BarcodeFormat.PDF_417);
        formats.add(BarcodeFormat.CODE_128);
        formats.add(BarcodeFormat.CODE_39);
        formats.add(BarcodeFormat.CODE_93);
        formats.add(BarcodeFormat.EAN_13);
        formats.add(BarcodeFormat.EAN_8);
        formats.add(BarcodeFormat.UPC_A);
        formats.add(BarcodeFormat.ITF);
        formats.add(BarcodeFormat.CODABAR);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, formats);
    }

    int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    TextView chip(String label) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextColor(0xFFFFFFFF);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(18), dp(9), dp(18), dp(9));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0x66000000);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), 0x33FFFFFF);
        view.setBackground(bg);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        preview = new TextureView(this);
        preview.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        preview.setSurfaceTextureListener(this);
        root.addView(preview);
        preview.setOnClickListener(v -> {
            if (hasCameraPermission()) {
                if (session == null) openIfReady();
                else triggerFocus();
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) || !askedCamera) {
                    requestCameraPermission();
                } else {
                    toast("请在系统应用设置中允许相机权限，或选择相册图片");
                }
            }
        });

        root.addView(new FrameOverlay(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(16), dp(14), 0);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        top.setLayoutParams(topLp);

        TextView close = chip("✕");
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        TextView title = new TextView(this);
        title.setText("扫一扫");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setPadding(dp(12), 0, 0, 0);
        top.addView(close);
        top.addView(title);
        root.addView(top);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        bottomLp.bottomMargin = dp(46);
        bottom.setLayoutParams(bottomLp);

        TextView pick = chip("相册");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickPhoto();
            }
        });
        torchBtn = chip("手电筒");
        torchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleTorch();
            }
        });
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.setMargins(dp(6), 0, dp(6), 0);
        bottom.addView(pick, chipLp);
        bottom.addView(torchBtn, chipLp);
        root.addView(bottom);

        TextView hint = new TextView(this);
        hint.setText("对准二维码或条码，自动识别");
        hint.setTextColor(0xCCFFFFFF);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        hintLp.bottomMargin = dp(14);
        hint.setLayoutParams(hintLp);
        root.addView(hint);

        setContentView(root);
        updateTorchButton();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        openIfReady();
    }

    @Override
    protected void onPause() {
        resumed = false;
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("askedCamera", askedCamera);
        state.putBoolean("pickingPhoto", pickingPhoto);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        frameThread.quitSafely();
        pool.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        preview.post(this::configurePreview);
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        openIfReady();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        configurePreview();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        closeCamera();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surface) {
    }

    private boolean hasCameraPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestCameraPermission() {
        askedCamera = true;
        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
    }

    private void openIfReady() {
        if (!resumed || finished || isFinishing() || pickingPhoto || decodingPhoto || !preview.isAvailable()
                || openingGeneration != -1 || device != null) return;
        if (!hasCameraPermission()) {
            if (!askedCamera && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) requestCameraPermission();
            return;
        }
        openCamera();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (hasCameraPermission()) openIfReady();
            else toast("没有相机权限，也可以用相册里的图片扫码");
        }
    }

    private void openCamera() {
        final int generation = ++cameraGeneration;
        openingGeneration = generation;
        try {
            String selected = null;
            CameraCharacteristics info = null;
            if (camManager != null) {
                for (String id : camManager.getCameraIdList()) {
                    CameraCharacteristics candidate = camManager.getCameraCharacteristics(id);
                    StreamConfigurationMap streams = candidate.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                    if (streams == null || streams.getOutputSizes(SurfaceTexture.class) == null
                            || streams.getOutputSizes(ImageFormat.YUV_420_888) == null) continue;
                    Integer facing = candidate.get(CameraCharacteristics.LENS_FACING);
                    if (selected == null || (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK)) {
                        selected = id;
                        info = candidate;
                    }
                    if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) break;
                }
            }
            if (selected == null || info == null) {
                cameraFailed(generation, "没有找到可用相机，可用相册图片扫码");
                return;
            }
            final CameraCharacteristics characteristics = info;
            StreamConfigurationMap streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            decodeSize = chooseSize(streams.getOutputSizes(ImageFormat.YUV_420_888), 16.0 / 9.0);
            previewSize = chooseSize(streams.getOutputSizes(SurfaceTexture.class),
                    (double) decodeSize.getWidth() / decodeSize.getHeight());
            Integer orientation = info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = orientation == null ? 0 : orientation;
            Integer lens = info.get(CameraCharacteristics.LENS_FACING);
            frontFacing = lens != null && lens == CameraCharacteristics.LENS_FACING_FRONT;
            hasFlash = Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
            configurePreview();
            camManager.openCamera(selected, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    if (generation != cameraGeneration || !resumed || finished || isFinishing()) {
                        camera.close();
                        return;
                    }
                    openingGeneration = -1;
                    device = camera;
                    startPreview(generation, characteristics);
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    cameraFailed(generation, "相机已断开，可点击预览重试或使用相册");
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    camera.close();
                    cameraFailed(generation, "相机打不开，可以用相册图片扫码");
                }

                @Override
                public void onClosed(CameraDevice camera) {
                    if (openingGeneration == generation) {
                        openingGeneration = -1;
                        if (generation != cameraGeneration) openIfReady();
                    }
                }
            }, mainHandler);
        } catch (Exception ignored) {
            openingGeneration = -1;
            cameraFailed(generation, "相机不可用，可以用相册图片扫码");
        }
    }

    private static Size chooseSize(Size[] sizes, double aspect) {
        Size best = null;
        double bestScore = -Double.MAX_VALUE;
        for (Size size : sizes) {
            int width = size.getWidth();
            int height = size.getHeight();
            if (width <= 0 || height <= 0) continue;
            long area = (long) width * height;
            double score = 1.6 * Math.log(Math.min(1, (double) MAX_DECODE_PIXELS / area))
                    + Math.log(Math.min(1, area / (double) MAX_DECODE_PIXELS))
                    - 2 * Math.abs(Math.log((double) width / height / aspect));
            if (score > bestScore) {
                bestScore = score;
                best = size;
            }
        }
        if (best == null) throw new IllegalArgumentException("No camera stream sizes");
        return best;
    }

    private int displayDegrees() {
        switch (getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90: return 90;
            case Surface.ROTATION_180: return 180;
            case Surface.ROTATION_270: return 270;
            default: return 0;
        }
    }

    private void configurePreview() {
        if (previewSize == null) return;
        int viewWidth = preview.getWidth();
        int viewHeight = preview.getHeight();
        if (viewWidth == 0 || viewHeight == 0) return;
        int display = displayDegrees();
        int orientation = (sensorOrientation + (frontFacing ? display : -display) + 360) % 360;
        boolean swapped = orientation == 90 || orientation == 270;
        float width = swapped ? previewSize.getHeight() : previewSize.getWidth();
        float height = swapped ? previewSize.getWidth() : previewSize.getHeight();
        float fill = Math.max(viewWidth / width, viewHeight / height);
        float cx = viewWidth / 2f;
        float cy = viewHeight / 2f;
        Matrix transform = new Matrix();
        // Camera2 already applies sensor orientation and front-camera mirroring to the texture.
        if (display % 180 != 0) {
            transform.setScale(height * fill / viewWidth, width * fill / viewHeight, cx, cy);
        } else {
            transform.setScale(width * fill / viewWidth, height * fill / viewHeight, cx, cy);
        }
        transform.postRotate(-display, cx, cy);
        preview.setTransform(transform);
    }

    private void startPreview(int generation, CameraCharacteristics characteristics) {
        try {
            SurfaceTexture texture = preview.getSurfaceTexture();
            if (texture == null || device == null) {
                closeCamera();
                return;
            }
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            previewSurface = new Surface(texture);
            reader = ImageReader.newInstance(decodeSize.getWidth(), decodeSize.getHeight(), ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(source -> onFrame(source, generation), frameHandler);
            requestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            requestBuilder.addTarget(previewSurface);
            requestBuilder.addTarget(reader.getSurface());
            setFocusMode(characteristics);
            device.createCaptureSession(Arrays.asList(previewSurface, reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession configured) {
                            if (generation != cameraGeneration || device == null) {
                                configured.close();
                                return;
                            }
                            session = configured;
                            try {
                                session.setRepeatingRequest(requestBuilder.build(), null, frameHandler);
                                updateTorchButton();
                                if (focusMode == CaptureRequest.CONTROL_AF_MODE_AUTO) triggerFocus();
                            } catch (Exception ignored) {
                                cameraFailed(generation, "相机预览失败，可用相册图片扫码");
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession configured) {
                            configured.close();
                            cameraFailed(generation, "相机预览失败，可用相册图片扫码");
                        }
                    }, mainHandler);
        } catch (Exception ignored) {
            cameraFailed(generation, "相机不可用，可以用相册图片扫码");
        }
    }

    private void setFocusMode(CameraCharacteristics characteristics) {
        focusMode = CaptureRequest.CONTROL_AF_MODE_OFF;
        int[] supported = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (supported == null) return;
        for (int preferred : new int[]{CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO, CaptureRequest.CONTROL_AF_MODE_AUTO,
                CaptureRequest.CONTROL_AF_MODE_OFF}) {
            for (int mode : supported) {
                if (mode == preferred) {
                    focusMode = mode;
                    requestBuilder.set(CaptureRequest.CONTROL_AF_MODE, mode);
                    return;
                }
            }
        }
    }

    private void triggerFocus() {
        if (requestBuilder == null || session == null || focusMode == CaptureRequest.CONTROL_AF_MODE_OFF) return;
        try {
            requestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
            session.capture(requestBuilder.build(), null, frameHandler);
            requestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
            session.capture(requestBuilder.build(), null, frameHandler);
        } catch (Exception ignored) {
        } finally {
            requestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        }
    }

    private void cameraFailed(int generation, String message) {
        if (generation != cameraGeneration) return;
        closeCamera();
        if (resumed && !isFinishing()) toast(message);
    }

    private void closeCamera() {
        cameraGeneration++;
        if (session != null) session.close();
        if (device != null) device.close();
        session = null;
        device = null;
        if (reader != null) {
            ImageReader staleReader = reader;
            staleReader.setOnImageAvailableListener(null, null);
            // Release on the frame thread, after any in-progress luminance read.
            if (!frameHandler.post(staleReader::close)) staleReader.close();
        }
        if (previewSurface != null) previewSurface.release();
        reader = null;
        previewSurface = null;
        requestBuilder = null;
        torch = false;
        updateTorchButton();
    }

    private void updateTorchButton() {
        torchBtn.setEnabled(session != null && hasFlash);
        torchBtn.setAlpha(torchBtn.isEnabled() ? 1f : 0.5f);
        torchBtn.setText(torch ? "关手电" : "手电筒");
    }

    private void toggleTorch() {
        if (requestBuilder == null || session == null || !hasFlash) return;
        boolean next = !torch;
        try {
            requestBuilder.set(CaptureRequest.FLASH_MODE,
                    next ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            session.setRepeatingRequest(requestBuilder.build(), null, frameHandler);
            torch = next;
            updateTorchButton();
        } catch (Exception ignored) {
            toast("手电筒不可用");
        }
    }

    private void onFrame(ImageReader source, int generation) {
        Frame data;
        try (Image image = source.acquireLatestImage()) {
            if (image == null) return;
            long now = SystemClock.elapsedRealtime();
            if (now - lastDecode < 190 || !busy.compareAndSet(false, true)) return;
            lastDecode = now;
            try {
                data = readLuminance(image);
            } catch (RuntimeException ignored) {
                busy.set(false);
                return;
            }
        } catch (IllegalStateException ignored) {
            return;
        }
        if (data == null) {
            busy.set(false);
            return;
        }
        try {
            pool.execute(() -> {
                try {
                    int w = data.width;
                    int h = data.height;
                    String text = decode(new PlanarYUVLuminanceSource(data.luma, w, h, 0, 0, w, h, false));
                    if (text == null && !Thread.currentThread().isInterrupted()) {
                        byte[] rotated = new byte[data.luma.length];
                        for (int y = 0; y < h; y++) {
                            for (int x = 0; x < w; x++) rotated[x * h + h - 1 - y] = data.luma[y * w + x];
                        }
                        text = decode(new PlanarYUVLuminanceSource(rotated, h, w, 0, 0, h, w, false));
                    }
                    String decoded = text;
                    if (decoded != null) mainHandler.post(() -> {
                        if (resumed && generation == cameraGeneration && !pickingPhoto && !decodingPhoto) {
                            deliver(decoded);
                        }
                    });
                } finally {
                    busy.set(false);
                }
            });
        } catch (RuntimeException ignored) {
            busy.set(false);
        }
    }

    private static final class Frame {
        final byte[] luma;
        final int width;
        final int height;

        Frame(byte[] luma, int width, int height) {
            this.luma = luma;
            this.width = width;
            this.height = height;
        }
    }

    private static Frame readLuminance(Image image) {
        Rect crop = image.getCropRect();
        int w = crop.width();
        int h = crop.height();
        if (w <= 0 || h <= 0) return null;
        Image.Plane y = image.getPlanes()[0];
        ByteBuffer buffer = y.getBuffer();
        int rowStride = y.getRowStride();
        int pixelStride = y.getPixelStride();
        int first = buffer.position() + crop.top * rowStride + crop.left * pixelStride;
        int last = first + (h - 1) * rowStride + (w - 1) * pixelStride;
        if (first < 0 || last >= buffer.limit()) return null;
        byte[] luma = new byte[w * h];
        for (int row = 0; row < h; row++) {
            int rowStart = first + row * rowStride;
            if (pixelStride == 1) {
                buffer.position(rowStart);
                buffer.get(luma, row * w, w);
            } else {
                for (int x = 0; x < w; x++) luma[row * w + x] = buffer.get(rowStart + x * pixelStride);
            }
        }
        return new Frame(luma, w, h);
    }

    // All callers run on the same executor, so the reusable ZXing reader never races.
    private String decode(LuminanceSource source) {
        try {
            return decodeOnce(source);
        } catch (NotFoundException ignored) {
            try {
                return decodeOnce(source.invert());
            } catch (NotFoundException noCode) {
                return null;
            }
        }
    }

    private String decodeOnce(LuminanceSource source) throws NotFoundException {
        try {
            Result result = zx.decode(new BinaryBitmap(new HybridBinarizer(source)), hints);
            return result.getText();
        } finally {
            zx.reset();
        }
    }

    private void deliver(String text) {
        if (finished || isFinishing() || isDestroyed() || text == null || text.isEmpty()) return;
        finished = true;
        preview.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_TEXT, text));
        finish();
    }

    private void pickPhoto() {
        if (finished || pickingPhoto || decodingPhoto) return;
        pickingPhoto = true;
        closeCamera();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && tryPicker(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"))) return;
        Intent picker = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        if (tryPicker(picker)) return;
        pickingPhoto = false;
        toast("打不开相册");
        openIfReady();
    }

    private boolean tryPicker(Intent intent) {
        try {
            startActivityForResult(intent, REQ_PICK);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK) return;
        pickingPhoto = false;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            openIfReady();
            return;
        }
        Uri uri = data.getData();
        decodingPhoto = true;
        closeCamera();
        pool.execute(() -> decodeUri(uri));
    }

    private void decodeUri(Uri uri) {
        Bitmap bitmap = null;
        String text = null;
        String message = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream stream = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(stream, null, options);
            }
            int width = options.outWidth;
            int height = options.outHeight;
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("Unreadable image");
            options.inJustDecodeBounds = false;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            options.inSampleSize = 1;
            while (Math.max(width, height) / options.inSampleSize > MAX_PHOTO_EDGE
                    || (long) (width / options.inSampleSize) * (height / options.inSampleSize) > 4_000_000L) {
                options.inSampleSize *= 2;
            }
            try (InputStream stream = getContentResolver().openInputStream(uri)) {
                bitmap = BitmapFactory.decodeStream(stream, null, options);
            }
            if (bitmap == null) throw new IllegalArgumentException("Unreadable image");
            int w = bitmap.getWidth();
            int h = bitmap.getHeight();
            int[] pixels = new int[w * h];
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            bitmap.recycle();
            bitmap = null;
            if (!Thread.currentThread().isInterrupted()) {
                text = decode(new RGBLuminanceSource(w, h, pixels));
                if (text == null) {
                    int[] rotated = new int[pixels.length];
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) rotated[x * h + h - 1 - y] = pixels[y * w + x];
                    }
                    text = decode(new RGBLuminanceSource(h, w, rotated));
                }
            }
            if (text == null) message = "图片里没找到二维码或条码";
        } catch (Exception ignored) {
            message = "图片读取失败，请换一张图重试";
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
        String decoded = text;
        String error = message;
        mainHandler.post(() -> {
            decodingPhoto = false;
            if (isFinishing() || isDestroyed()) return;
            if (decoded != null) deliver(decoded);
            else {
                if (error != null) toast(error);
                openIfReady();
            }
        });
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    /** 取景框：四周压暗 + 白色圆角框 + 四角加粗。 */
    static final class FrameOverlay extends View {

        final Paint dim = new Paint();
        final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint corner = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF box = new RectF();

        FrameOverlay(Context context) {
            super(context);
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            dim.setColor(0x73000000);
            dim.setStyle(Paint.Style.FILL);
            frame.setColor(0x66FFFFFF);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(dp(context, 1.5f));
            corner.setColor(0xFFFFFFFF);
            corner.setStyle(Paint.Style.STROKE);
            corner.setStrokeWidth(dp(context, 3.5f));
            corner.setStrokeCap(Paint.Cap.ROUND);
        }

        static float dp(Context context, float value) {
            return value * context.getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) return;
            float side = Math.min(w, h) * 0.68f;
            float left = (w - side) / 2f;
            float top = (h - side) / 2f - dp(getContext(), 20);
            box.set(left, top, left + side, top + side);

            canvas.drawRect(0, 0, w, box.top, dim);
            canvas.drawRect(0, box.bottom, w, h, dim);
            canvas.drawRect(0, box.top, box.left, box.bottom, dim);
            canvas.drawRect(box.right, box.top, w, box.bottom, dim);

            float radius = dp(getContext(), 16);
            canvas.drawRoundRect(box, radius, radius, frame);

            float len = dp(getContext(), 26);
            float off = dp(getContext(), 3);
            RectF tl = new RectF(box.left - off, box.top - off, box.left + len, box.top + len);
            RectF tr = new RectF(box.right - len, box.top - off, box.right + off, box.top + len);
            RectF bl = new RectF(box.left - off, box.bottom - len, box.left + len, box.bottom + off);
            RectF br = new RectF(box.right - len, box.bottom - len, box.right + off, box.bottom + off);
            drawCorner(canvas, tl, true, true);
            drawCorner(canvas, tr, false, true);
            drawCorner(canvas, bl, true, false);
            drawCorner(canvas, br, false, false);
        }

        void drawCorner(Canvas canvas, RectF r, boolean leftSide, boolean topSide) {
            float x1 = leftSide ? r.left : r.right;
            float x2 = leftSide ? r.right : r.left;
            float y1 = topSide ? r.top : r.bottom;
            float y2 = topSide ? r.bottom : r.top;
            canvas.drawLine(x1, y1, x2, y1, corner);
            canvas.drawLine(x1, y1, x1, y2, corner);
        }
    }
}