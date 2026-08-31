package com.example.udpvideo;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.InputStream;
import java.net.InetAddress;
import java.util.Locale;

/**
 * 播放页。
 *
 * 默认纯黑屏。启动 UDP 服务监听控制命令：
 *   PLAY <编号或路径>   单次播放，结束后黑屏回传 PLAY_END
 *   LOOP <编号或路径>   循环播放，不自动结束
 *   HOLD <编号或路径>   留帧播放，结束后停在最后一帧，回传 PLAY_END
 *        - 编号 001~099：自动查找 视频根目录/01/001.* （视频或图片，最多99路）
 *        - 视频根目录支持普通文件路径和 SAF content:// Uri（U 盘等外部存储）
 *        - 完整路径/URL：直接播放
 *        - 视频：按上述模式播放
 *        - 图片：静止显示保持当前状态（三种模式对图片效果相同）
 *   STOP         停止播放，画面回到黑屏
 *   PAUSE        暂停（仅视频有效）
 *   RESUME       恢复（仅视频有效）
 *   PING         心跳测试
 *
 * 状态回传到设置页配置的远端 IP:端口：
 *   PLAY_OK / PLAY_ERR / PLAY_END / PLAY_STOP / PAUSE_OK / RESUME_OK / PONG
 */
public class PlayerActivity extends Activity implements SurfaceHolder.Callback {

    private SurfaceView surfaceView;
    private ImageView imageView;
    private View blackOverlay;
    private View screenOffOverlay;
    private TextView statusView;
    private SurfaceHolder holder;

    private MediaPlayer player;
    private String currentUrl;
    private String currentInput;    // 用户发送的原始命令参数（用于回传，如 "001"）
    private String currentMediaType; // "video" / "image" / "screensaver" / null
    private String currentPlayMode;   // "single" / "loop" / "hold"
    private boolean debugVisible;

    private UdpCommandServer server;
    private String remoteIp;
    private int remotePort;
    private int listenPort;
    private String videoRoot;

    private final Handler ui = new Handler(Looper.getMainLooper());

    // 支持的视频扩展名（按优先级）
    private static final String[] VIDEO_EXTS = {
            ".mp4", ".mkv", ".avi", ".mov", ".flv", ".ts", ".wmv", ".rmvb", ".3gp", ".m4v"
    };
    // 支持的图片扩展名
    private static final String[] IMAGE_EXTS = {
            ".jpg", ".jpeg", ".png", ".bmp", ".webp", ".gif"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();
        setContentView(R.layout.activity_player);

        surfaceView = findViewById(R.id.surface);
        imageView = findViewById(R.id.imageView);
        blackOverlay = findViewById(R.id.black_overlay);
        screenOffOverlay = findViewById(R.id.screen_off_overlay);
        statusView = findViewById(R.id.status);
        holder = surfaceView.getHolder();
        holder.addCallback(this);

        SharedPreferences sp = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        remoteIp = Prefs.getString(sp, Prefs.KEY_REMOTE_IP, Prefs.DEFAULT_REMOTE_IP);
        remotePort = Prefs.getInt(sp, Prefs.KEY_REMOTE_PORT, Prefs.DEFAULT_REMOTE_PORT);
        listenPort = Prefs.getInt(sp, Prefs.KEY_LISTEN_PORT, Prefs.DEFAULT_LISTEN_PORT);
        videoRoot = Prefs.getString(sp, Prefs.KEY_VIDEO_ROOT, Prefs.DEFAULT_VIDEO_ROOT);
        debugVisible = Prefs.getBoolean(sp, Prefs.KEY_DEBUG_VISIBLE, Prefs.DEFAULT_DEBUG_VISIBLE);

        // 根据设置页的调试开关决定是否显示左上角状态信息
        statusView.setVisibility(debugVisible ? View.VISIBLE : View.GONE);

        updateIdleStatus();
        startServer();
    }

    private void updateIdleStatus() {
        statusView.setText("监听:" + listenPort + "  回传:" + remoteIp + ":" + remotePort
                + "\n视频目录:" + videoRoot
                + "\n空闲（黑屏），等待控制命令…");
    }

    // ---------------- UDP 服务 ----------------

    private void startServer() {
        try {
            InetAddress addr = InetAddress.getByName(remoteIp);
            server = new UdpCommandServer(listenPort, addr, remotePort, new UdpCommandServer.Listener() {
                @Override
                public void onCommand(String raw, String cmd, String arg) {
                    ui.post(() -> handleCommand(raw, cmd, arg));
                }

                @Override
                public void onServerError(String message) {
                    ui.post(() -> {
                        statusView.setText("UDP服务错误: " + message);
                        Toast.makeText(PlayerActivity.this, "UDP监听失败: " + message, Toast.LENGTH_LONG).show();
                    });
                }
            });
            server.start();
        } catch (Exception e) {
            statusView.setText("启动UDP失败: " + e.getMessage());
        }
    }

    private void handleCommand(String raw, String cmd, String arg) {
        switch (cmd) {
            case "PLAY":
                startPlayback(arg, "single");
                break;
            case "LOOP":
                startPlayback(arg, "loop");
                break;
            case "HOLD":
                startPlayback(arg, "hold");
                break;
            case "STOP":
                stopPlayback();
                break;
            case "PAUSE":
                if ("video".equals(currentMediaType) && player != null && player.isPlaying()) {
                    player.pause();
                    send("PAUSE_OK");
                }
                break;
            case "RESUME":
                if ("video".equals(currentMediaType) && player != null && !player.isPlaying() && currentUrl != null) {
                    player.start();
                    send("RESUME_OK");
                }
                break;
            case "PING":
                send("PONG");
                break;
            case "1":
                setScreenSignal(true); // 亮屏（有视频信号）
                send("SIGNAL_ON");
                break;
            case "2":
                setScreenSignal(false); // 息屏（无视频信号）
                send("SIGNAL_OFF");
                break;
            default:
                send("CMD_UNKNOWN " + raw);
                break;
        }
    }

    // ---------------- 媒体解析 ----------------

    /**
     * 解析 PLAY 参数为实际媒体路径（文件路径或 content:// Uri）。
     * - 纯数字 001~099：在 视频根目录/01/ 下查找对应编号的视频或图片
     * - 其他：视为完整路径或 URL
     */
    private String resolveMediaPath(String input) {
        if (input == null || input.trim().isEmpty()) {
            return null;
        }
        input = input.trim();

        // 编号模式：1~3位数字
        if (input.matches("\\d{1,3}")) {
            int num;
            try {
                num = Integer.parseInt(input);
            } catch (Exception e) {
                return null;
            }
            if (num < 1 || num > 99) {
                return null; // 最多支持99路
            }
            String baseName = String.format(Locale.US, "%03d", num);

            // videoRoot 是用户在设置页直接选择的媒体目录（如 U 盘的 01 文件夹），直接在其中查找文件
                if (videoRoot != null && videoRoot.startsWith("content://")) {
                    return findFileInContentTree(videoRoot, baseName);
                } else {
                    File dir = new File(videoRoot);
                    for (String ext : VIDEO_EXTS) {
                        File f = new File(dir, baseName + ext);
                        if (f.exists()) {
                            return f.getAbsolutePath();
                        }
                    }
                    for (String ext : IMAGE_EXTS) {
                        File f = new File(dir, baseName + ext);
                        if (f.exists()) {
                            return f.getAbsolutePath();
                        }
                    }
                    return null; // 编号对应文件不存在
                }
        }

        // 完整路径或 URL
        return input;
    }

    /**
     * 在 SAF content:// 目录中查找名为 baseName+扩展名 的文件。
     * 用于访问 U 盘、SD 卡等外部存储。用户直接选择到媒体目录（如 01 文件夹）。
     */
    private String findFileInContentTree(String treeUriStr, String baseName) {
        try {
            Uri treeUri = Uri.parse(treeUriStr);
            DocumentFile root = DocumentFile.fromTreeUri(this, treeUri);
            if (root == null) return null;
            for (DocumentFile file : root.listFiles()) {
                String name = file.getName();
                if (name == null) continue;
                for (String ext : VIDEO_EXTS) {
                    if (name.equalsIgnoreCase(baseName + ext)) {
                        return file.getUri().toString();
                    }
                }
                for (String ext : IMAGE_EXTS) {
                    if (name.equalsIgnoreCase(baseName + ext)) {
                        return file.getUri().toString();
                    }
                }
            }
        } catch (Exception e) {
            // 权限丢失或目录不可访问
        }
        return null;
    }

    private boolean isImageFile(String path) {
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.US);
        for (String ext : IMAGE_EXTS) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    /** 判断路径是否为 content:// Uri（SAF 外部存储，如 U 盘） */
    private boolean isContentUri(String path) {
        return path != null && path.startsWith("content://");
    }

    // ---------------- 播放控制 ----------------

    private void startPlayback(String input, String playMode) {
        if (input == null || input.trim().isEmpty()) {
            send("PLAY_ERR  EMPTY_INPUT");
            return;
        }
        String path = resolveMediaPath(input);
        if (path == null) {
            send("PLAY_ERR " + input + " NOT_FOUND");
            return;
        }

        // 先停止当前播放（视频或图片）
        stopCurrentSilently();

        currentInput = input; // 保存用户原始输入，用于回传数据（简洁名称）
        currentUrl = path;
        currentPlayMode = playMode;

        if (isImageFile(path)) {
            showImage(path);
        } else {
            startVideo(path, playMode);
        }
    }

    /** 播放视频，playMode: single(单次) / loop(循环) / hold(留帧) */
    private void startVideo(String path, String playMode) {
        currentMediaType = "video";
        imageView.setVisibility(View.GONE);
        blackOverlay.setVisibility(View.GONE); // 隐藏黑色覆盖层，显示视频
        surfaceView.setVisibility(View.VISIBLE);
        String modeText = "single".equals(playMode) ? "单次" : ("loop".equals(playMode) ? "循环" : "留帧");
        statusView.setText("正在播放视频[" + modeText + "]: " + path);

        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            // content:// Uri（U 盘）和普通文件路径/网络 URL 统一处理
            if (isContentUri(path) || path.startsWith("http://") || path.startsWith("https://")
                    || path.startsWith("rtsp://") || path.startsWith("file://")) {
                mp.setDataSource(this, Uri.parse(path));
            } else {
                mp.setDataSource(path);
            }
            if (holder != null && holder.getSurface() != null && holder.getSurface().isValid()) {
                mp.setDisplay(holder);
            }
            // 循环模式：设置循环播放，onCompletion 不会被触发
            if ("loop".equals(playMode)) {
                mp.setLooping(true);
            }
            mp.setOnPreparedListener(p -> {
                try {
                    p.start();
                    send("PLAY_OK " + getCurrentName()); // 成功播放，回传简洁名称
                } catch (Exception e) {
                    send("PLAY_ERR " + getCurrentName() + " START_FAIL");
                }
            });
            mp.setOnCompletionListener(p -> {
                if ("hold".equals(playMode)) {
                    // 留帧模式：不释放播放器，保持最后一帧静止显示
                    statusView.setText("播放结束[留帧]: " + getCurrentName());
                    send("PLAY_END " + getCurrentName()); // 播放结束，回传数据（画面保持最后一帧）
                } else {
                    // 单次模式：播放结束后显示屏保图片（无屏保则黑屏）
                    showScreensaver();
                    send("PLAY_END " + getCurrentName()); // 播放结束，回传数据
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                showScreensaver(); // 播放失败后显示屏保
                send("PLAY_ERR " + getCurrentName() + " code=" + what + "," + extra);
                return true;
            });
            mp.prepareAsync();
            player = mp;
        } catch (Exception e) {
            showScreensaver(); // 播放异常后显示屏保
            send("PLAY_ERR " + getCurrentName() + " " + e.getMessage());
        }
    }

    /** 显示图片（静止保持当前状态），支持普通文件路径和 content:// Uri */
    private void showImage(String path) {
        currentMediaType = "image";
        surfaceView.setVisibility(View.GONE);
        blackOverlay.setVisibility(View.GONE); // 隐藏黑色覆盖层，显示图片
        imageView.setVisibility(View.VISIBLE);
        statusView.setText("正在显示图片: " + path);

        // 后台线程解码图片，避免阻塞主线程
        new Thread(() -> {
            try {
                Bitmap bitmap = decodeSampledBitmap(path, 3840, 2160);
                if (bitmap == null) {
                    ui.post(() -> {
                        send("PLAY_ERR " + getCurrentName() + " DECODE_FAIL");
                        showScreensaver(); // 图片解码失败后显示屏保
                    });
                    return;
                }
                ui.post(() -> {
                    imageView.setImageBitmap(bitmap);
                    send("PLAY_OK " + getCurrentName()); // 图片显示成功，回传简洁名称
                });
            } catch (Exception e) {
                ui.post(() -> {
                    send("PLAY_ERR " + getCurrentName() + " " + e.getMessage());
                    showScreensaver(); // 图片加载异常后显示屏保
                });
            }
        }).start();
    }

    /** 采样解码大图，避免 OOM 和纹理尺寸超限。支持文件路径和 content:// Uri */
    private Bitmap decodeSampledBitmap(String path, int reqWidth, int reqHeight) {
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try {
            if (isContentUri(path)) {
                try (InputStream is = getContentResolver().openInputStream(Uri.parse(path))) {
                    BitmapFactory.decodeStream(is, null, options);
                }
            } else {
                BitmapFactory.decodeFile(path, options);
            }
        } catch (Exception e) {
            return null;
        }

        options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight);
        options.inJustDecodeBounds = false;
        try {
            if (isContentUri(path)) {
                try (InputStream is = getContentResolver().openInputStream(Uri.parse(path))) {
                    return BitmapFactory.decodeStream(is, null, options);
                }
            } else {
                return BitmapFactory.decodeFile(path, options);
            }
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
    }

    private int calculateInSampleSize(BitmapFactory.Options options, int reqWidth, int reqHeight) {
        final int height = options.outHeight;
        final int width = options.outWidth;
        int inSampleSize = 1;
        if (height > reqHeight || width > reqWidth) {
            final int halfHeight = height / 2;
            final int halfWidth = width / 2;
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }
        return inSampleSize;
    }

    /** 收到 STOP 命令：停止当前播放，切换到屏保画面（无屏保则黑屏），并回传 PLAY_STOP */
    private void stopPlayback() {
        String name = getCurrentName();
        String type = currentMediaType;
        showScreensaver(); // 停止后显示屏保图片（无屏保则黑屏）
        send("PLAY_STOP " + (type == null ? "" : type + " ") + name);
    }

    /** 静默停止当前播放（不回传数据），释放资源并回到黑屏 */
    private void stopCurrentSilently() {
        // 释放视频
        if (player != null) {
            try {
                player.setOnPreparedListener(null);
                player.setOnCompletionListener(null);
                player.setOnErrorListener(null);
                player.stop();
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        // 清除图片
        if (imageView != null) {
            imageView.setImageDrawable(null);
            imageView.setVisibility(View.GONE);
        }
        // 显示黑色覆盖层，强制覆盖 SurfaceView 最后一帧，实现纯黑屏
        if (blackOverlay != null) {
            blackOverlay.setVisibility(View.VISIBLE);
        }
        currentUrl = null;
        currentInput = null;
        currentMediaType = null;
        currentPlayMode = null;
        updateIdleStatus();
    }

    /**
     * 停止播放后显示屏保画面。
     * 在视频根目录下查找 999.jpg（也支持 999.jpeg/png/webp/bmp）作为屏保图片；
     * 不存在或加载失败则显示纯黑屏。
     */
    private void showScreensaver() {
        // 先释放视频播放器
        if (player != null) {
            try {
                player.setOnPreparedListener(null);
                player.setOnCompletionListener(null);
                player.setOnErrorListener(null);
                player.stop();
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }

        currentUrl = null;
        currentPlayMode = null;
        currentMediaType = "screensaver";

        // 查找屏保图片
        String screensaverPath = findScreensaverImage();

        if (screensaverPath != null) {
            // 显示屏保图片
            surfaceView.setVisibility(View.GONE);
            blackOverlay.setVisibility(View.GONE);
            imageView.setVisibility(View.VISIBLE);
            statusView.setText("屏保中: " + screensaverPath);

            new Thread(() -> {
                try {
                    Bitmap bitmap = decodeSampledBitmap(screensaverPath, 3840, 2160);
                    if (bitmap != null) {
                        ui.post(() -> imageView.setImageBitmap(bitmap));
                    } else {
                        ui.post(() -> showBlackScreen());
                    }
                } catch (Exception e) {
                    ui.post(() -> showBlackScreen());
                }
            }).start();
        } else {
            showBlackScreen();
        }
    }

    /** 在视频根目录下查找屏保图片 999.jpg（支持普通路径和 content:// Uri） */
    private String findScreensaverImage() {
        if (videoRoot == null) return null;
        String[] names = {"999.jpg", "999.jpeg", "999.png", "999.webp", "999.bmp"};
        try {
            if (videoRoot.startsWith("content://")) {
                DocumentFile root = DocumentFile.fromTreeUri(this, Uri.parse(videoRoot));
                if (root != null) {
                    for (String name : names) {
                        DocumentFile f = root.findFile(name);
                        if (f != null && f.isFile()) {
                            return f.getUri().toString();
                        }
                    }
                }
            } else {
                File dir = new File(videoRoot);
                for (String name : names) {
                    File f = new File(dir, name);
                    if (f.exists()) {
                        return f.getAbsolutePath();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** 纯黑屏：清除图片，显示黑色覆盖层 */
    private void showBlackScreen() {
        if (imageView != null) {
            imageView.setImageDrawable(null);
            imageView.setVisibility(View.GONE);
        }
        if (blackOverlay != null) {
            blackOverlay.setVisibility(View.VISIBLE);
        }
        if (surfaceView != null) {
            surfaceView.setVisibility(View.VISIBLE);
        }
        currentMediaType = null;
        updateIdleStatus();
    }

    /**
     * 控制屏幕输出信号。
     * 息屏时：显示纯黑全屏覆盖层 + 窗口亮度置0，双重保证屏幕完全黑（无信号效果）。
     * 亮屏时：隐藏息屏覆盖层 + 恢复系统亮度。
     * @param on true=亮屏（有视频信号），false=息屏（无视频信号）
     */
    private void setScreenSignal(boolean on) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (on) {
            // 亮屏：隐藏息屏覆盖层，恢复系统亮度
            if (screenOffOverlay != null) {
                screenOffOverlay.setVisibility(View.GONE);
            }
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            // 息屏：显示纯黑覆盖层（覆盖所有内容），亮度置0
            if (screenOffOverlay != null) {
                screenOffOverlay.setVisibility(View.VISIBLE);
                screenOffOverlay.bringToFront();
            }
            lp.screenBrightness = 0f;
        }
        getWindow().setAttributes(lp);
    }

    /** 获取用于回传的简洁名称：优先用用户发送的原始参数（如 "001"），其次用完整路径 */
    private String getCurrentName() {
        if (currentInput != null && !currentInput.isEmpty()) {
            return currentInput;
        }
        return currentUrl != null ? currentUrl : "";
    }

    private void send(String text) {
        if (server != null) {
            server.send(text);
        }
    }

    // ---------------- Surface 回调 ----------------

    @Override
    public void surfaceCreated(SurfaceHolder h) {
    }

    @Override
    public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) {
        if (player != null) {
            stopCurrentSilently();
        }
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (server != null) {
            server.close();
        }
        stopCurrentSilently();
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
}
