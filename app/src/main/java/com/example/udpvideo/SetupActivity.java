package com.example.udpvideo;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.Manifest;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.Editable;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.net.InetAddress;

/**
 * 启动设置页。
 *
 * 软件刚打开时显示，可自定义：
 *  - 远端 IP / 端口：播放器回传状态数据的目标地址
 *  - 本地监听端口：接收控制命令的端口
 * 5 秒内未点击“确认启动”则自动退出。
 */
public class SetupActivity extends Activity {

    private EditText ipEdit;
    private EditText portEdit;
    private EditText listenEdit;
    private EditText videoRootEdit;
    private Button pickDirButton;
    private CheckBox debugCheckBox;
    private TextView countdownView;
    private Button okButton;
    private CountDownTimer timer;

    /** 通过文件选择器选中的 content:// Uri（U 盘等外部存储），为 null 表示使用输入框中的文件路径 */
    private String pickedContentUri = null;
    /** 程序化设置 videoRootEdit 文本时忽略文本变化监听，避免误清 pickedContentUri */
    private boolean ignoreVideoRootTextChange = false;

    private static final long COUNTDOWN_MS = 5000;
    private static final long TICK_MS = 1000;
    private static final int REQ_STORAGE = 1001;
    private static final int REQ_OPEN_TREE = 2001;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();
        setContentView(R.layout.activity_setup);

        ipEdit = findViewById(R.id.edit_ip);
        portEdit = findViewById(R.id.edit_remote_port);
        listenEdit = findViewById(R.id.edit_listen_port);
        videoRootEdit = findViewById(R.id.edit_video_root);
        pickDirButton = findViewById(R.id.btn_pick_dir);
        debugCheckBox = findViewById(R.id.check_debug);
        countdownView = findViewById(R.id.countdown);
        okButton = findViewById(R.id.btn_ok);

        // 端口只允许数字
        portEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        listenEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        portEdit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        listenEdit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});

        // 读取上次保存的值作为默认
        SharedPreferences sp = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        ipEdit.setText(Prefs.getString(sp, Prefs.KEY_REMOTE_IP, Prefs.DEFAULT_REMOTE_IP));
        portEdit.setText(String.valueOf(Prefs.getInt(sp, Prefs.KEY_REMOTE_PORT, Prefs.DEFAULT_REMOTE_PORT)));
        listenEdit.setText(String.valueOf(Prefs.getInt(sp, Prefs.KEY_LISTEN_PORT, Prefs.DEFAULT_LISTEN_PORT)));
        debugCheckBox.setChecked(Prefs.getBoolean(sp, Prefs.KEY_DEBUG_VISIBLE, Prefs.DEFAULT_DEBUG_VISIBLE));

        // 视频目录：如果保存的是 content:// Uri（U 盘等），显示友好目录名而非原始 Uri
        String savedRoot = Prefs.getString(sp, Prefs.KEY_VIDEO_ROOT, Prefs.DEFAULT_VIDEO_ROOT);
        if (savedRoot != null && savedRoot.startsWith("content://")) {
            pickedContentUri = savedRoot;
            String friendlyName = getFriendlyDirName(savedRoot);
            ignoreVideoRootTextChange = true;
            videoRootEdit.setText(friendlyName != null ? friendlyName : savedRoot);
            ignoreVideoRootTextChange = false;
        } else {
            videoRootEdit.setText(savedRoot);
        }

        // 选择目录按钮：启动系统文件选择器，支持 U 盘等外部存储
        pickDirButton.setOnClickListener(v -> launchDirectoryPicker());

        okButton.setOnClickListener(v -> onConfirm());

        // 用户有输入或点击动作时暂停倒计时
        attachActionListeners();

        // 请求存储权限（播放 /sdcard 下的视频需要）
        requestStoragePermission();

        startCountdown();
    }

    private void startCountdown() {
        timer = new CountDownTimer(COUNTDOWN_MS, TICK_MS) {
            @Override
            public void onTick(long millisUntilFinished) {
                int sec = (int) Math.ceil(millisUntilFinished / 1000.0);
                countdownView.setText("将在 " + sec + " 秒后自动进入");
            }

            @Override
            public void onFinish() {
                countdownView.setText("自动进入播放页…");
                onConfirm(); // 5秒未确认，自动进入播放页
            }
        }.start();
    }

    /** 用户有输入或点击动作时暂停倒计时，需手动点击启动 */
    private void pauseCountdown() {
        if (timer != null) {
            timer.cancel();
            timer = null;
            countdownView.setText("计时已暂停，请点击下方按钮启动");
        }
    }

    /** 给输入框绑定动作监听：文本变化或获得焦点时暂停倒计时 */
    private void attachActionListeners() {
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                pauseCountdown();
            }
            @Override public void afterTextChanged(Editable s) {}
        };
        View.OnFocusChangeListener focusListener = (v, hasFocus) -> {
            if (hasFocus) pauseCountdown();
        };
        EditText[] edits = {ipEdit, portEdit, listenEdit, videoRootEdit};
        for (EditText e : edits) {
            e.addTextChangedListener(watcher);
            e.setOnFocusChangeListener(focusListener);
        }

        // videoRootEdit 专属监听：用户手动编辑时清除通过选择器选中的 content Uri
        videoRootEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!ignoreVideoRootTextChange) {
                    pickedContentUri = null;
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    /** 启动系统目录选择器（SAF），支持选择 U 盘、SD 卡等外部存储目录 */
    private void launchDirectoryPicker() {
        pauseCountdown(); // 用户有操作，暂停计时
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQ_OPEN_TREE);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开目录选择器: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_TREE && resultCode == RESULT_OK && data != null) {
            Uri treeUri = data.getData();
            if (treeUri == null) return;
            try {
                // 持久化读取权限，重启后仍可访问该目录（含 U 盘）
                getContentResolver().takePersistableUriPermission(treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            // 保存完整 content Uri，输入框只显示友好目录名（避免 Uri 乱码）
            pickedContentUri = treeUri.toString();
            String friendlyName = getFriendlyDirName(treeUri.toString());
            ignoreVideoRootTextChange = true;
            videoRootEdit.setText(friendlyName != null ? friendlyName : treeUri.toString());
            ignoreVideoRootTextChange = false;
            Toast.makeText(this, "已选择目录: " + (friendlyName != null ? friendlyName : treeUri.toString()),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** 从 content:// Uri 获取友好的目录显示名（如 "01"、"U盘视频"） */
    private String getFriendlyDirName(String contentUriStr) {
        try {
            DocumentFile doc = DocumentFile.fromTreeUri(this, Uri.parse(contentUriStr));
            if (doc != null && doc.getName() != null) {
                return doc.getName();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void onConfirm() {
        String ip = ipEdit.getText().toString().trim();
        String portStr = portEdit.getText().toString().trim();
        String listenStr = listenEdit.getText().toString().trim();

        // 视频目录：优先使用选择器选中的 content Uri（U 盘等），否则使用输入框中的文件路径
        String videoRoot = (pickedContentUri != null) ? pickedContentUri : videoRootEdit.getText().toString().trim();

        // 校验 IP
        if (!isValidIp(ip)) {
            Toast.makeText(this, "IP地址格式不正确", Toast.LENGTH_SHORT).show();
            return;
        }
        int remotePort = parseInt(portStr, Prefs.DEFAULT_REMOTE_PORT);
        int listenPort = parseInt(listenStr, Prefs.DEFAULT_LISTEN_PORT);
        if (remotePort < 1 || remotePort > 65535 || listenPort < 1 || listenPort > 65535) {
            Toast.makeText(this, "端口号需在 1-65535 之间", Toast.LENGTH_SHORT).show();
            return;
        }
        if (videoRoot.isEmpty()) {
            videoRoot = Prefs.DEFAULT_VIDEO_ROOT;
        }

        // 保存设置
        SharedPreferences sp = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        Prefs.putString(sp, Prefs.KEY_REMOTE_IP, ip);
        Prefs.putInt(sp, Prefs.KEY_REMOTE_PORT, remotePort);
        Prefs.putInt(sp, Prefs.KEY_LISTEN_PORT, listenPort);
        Prefs.putString(sp, Prefs.KEY_VIDEO_ROOT, videoRoot);
        Prefs.putBoolean(sp, Prefs.KEY_DEBUG_VISIBLE, debugCheckBox.isChecked());

        if (timer != null) {
            timer.cancel();
        }

        // 进入播放页
        startActivityForResult(new android.content.Intent(this, PlayerActivity.class), 0);
    }

    private void requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES}, REQ_STORAGE);
            }
        } else {
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        // 权限结果不阻塞启动，播放时若权限不足会回传 PLAY_ERR
    }

    private int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private boolean isValidIp(String ip) {
        if (ip == null || ip.isEmpty()) {
            return false;
        }
        try {
            InetAddress addr = InetAddress.getByName(ip);
            return addr != null;
        } catch (Exception e) {
            return false;
        }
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

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (timer != null) {
            timer.cancel();
        }
    }
}
