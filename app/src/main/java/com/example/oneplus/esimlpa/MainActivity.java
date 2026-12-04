package com.example.oneplus.esimlpa;

import android.app.Activity;
import android.os.Bundle;
import android.se.omapi.Channel;
import android.se.omapi.Reader;
import android.se.omapi.SEService;
import android.se.omapi.Session;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.Locale;

/**
 * Minimal OMAPI probe app: connects to the UICC/eUICC and tries to read the EID.
 * Real LPA profile download/management is out of scope for this skeleton.
 */
public class MainActivity extends Activity implements SEService.OnConnectedListener {

    static {
        System.loadLibrary("native-esim");
    }

    private static native String nativeBuildInfo();

    private static native String nativeParseEid(byte[] apduResponse);

    private static final String EUICC_AID = "A0000005591010FFFFFFFF8900000100";
    private static final String GET_EID_APDU = "80CA004800";

    // SHA-1 of THIS APK's signing certificate (CI keystore). Add this value to the
    // card's ARA-M whitelist via STK menu: SIM toolkit -> Settings -> ARA-M SHA-1.
    private static final String APK_SIGNATURE_SHA1 = "DD432673D2A321E61AD71EFCEA01DADD5ECF84CB";

    // Preloaded ARA-M of the blank card (EasyEUICC official signing cert), for reference.
    private static final String CARD_PRELOADED_SHA1 = "2A2FA878BC7C3354C2CF82935A5945A3EDAE4AFA";

    private SEService seService;
    private TextView statusView;
    private Button readButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scrollView = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        root.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText("OnePlus eSIM LPA (OMAPI 探针)");
        title.setTextSize(20);
        title.setPadding(0, 0, 0, dp(10));
        root.addView(title);

        TextView buildInfo = new TextView(this);
        buildInfo.setText(nativeBuildInfo());
        buildInfo.setTextSize(13);
        root.addView(buildInfo);

        TextView araInfo = new TextView(this);
        araInfo.setText("本 APK 签名 SHA-1（需写入卡片 ARA-M）：\n"
                + APK_SIGNATURE_SHA1
                + "\n\n卡片预置的 EasyEUICC ARA-M（参考）：\n"
                + CARD_PRELOADED_SHA1
                + "\n\n写卡：STK 菜单 → Settings → ARA-M SHA-1 → 选空位 → 输入上面第一行");
        araInfo.setTextSize(12);
        araInfo.setTextIsSelectable(true);
        araInfo.setPadding(0, dp(6), 0, 0);
        root.addView(araInfo);

        readButton = new Button(this);
        readButton.setText("读取 EID");
        readButton.setEnabled(false);
        ViewGroup.MarginLayoutParams buttonParams =
                new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonParams.topMargin = dp(18);
        buttonParams.bottomMargin = dp(14);
        readButton.setLayoutParams(buttonParams);
        readButton.setOnClickListener(view -> readEidAsync());
        root.addView(readButton);

        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setTextIsSelectable(true);
        root.addView(statusView);

        scrollView.addView(root);
        setContentView(scrollView);

        connectSeService();
    }

    private void connectSeService() {
        try {
            append("正在连接 OMAPI 服务…\n");
            // Three-arg constructor is the only public one since API 28.
            seService = new SEService(this, Runnable::run, this);
        } catch (SecurityException e) {
            append("SecurityException: " + e.getMessage() + "\n");
        } catch (Exception e) {
            append("OMAPI 初始化失败: " + e.getClass().getSimpleName() + " - " + e.getMessage() + "\n");
        }
    }

    @Override
    public void onConnected() {
        runOnUiThread(() -> {
            append("OMAPI 已连接，Open Mobile API 版本: "
                    + (seService == null ? "?" : seService.getVersion()) + "\n");
            readButton.setEnabled(true);
        });
    }

    private void readEidAsync() {
        readButton.setEnabled(false);
        append("\n开始读取 EID…\n");
        new Thread(() -> {
            String result;
            try {
                result = doReadEid();
            } catch (SecurityException e) {
                result = "SecurityException: " + e.getMessage()
                        + "\n本 APK 签名未在卡片 ARA-M 白名单中。"
                        + "\n请在 STK 菜单 → Settings → ARA-M SHA-1 添加 " + APK_SIGNATURE_SHA1 + " 后重试。";
            } catch (Exception e) {
                result = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            final String text = result;
            runOnUiThread(() -> {
                append(text + "\n");
                readButton.setEnabled(true);
            });
        }).start();
    }

    private String doReadEid() throws IOException {
        if (seService == null || !seService.isConnected()) {
            throw new IOException("SEService 尚未连接");
        }

        StringBuilder log = new StringBuilder();
        Reader[] readers = seService.getReaders();
        for (Reader reader : readers) {
            boolean present = reader.isSecureElementPresent();
            log.append("Reader ").append(reader.getName())
                    .append(" present=").append(present).append("\n");
            if (!present) {
                continue;
            }

            Session session = null;
            Channel channel = null;
            try {
                session = reader.openSession();
                try {
                    channel = session.openLogicalChannel(hexToBytes(EUICC_AID));
                } catch (Exception ignored) {
                    // Some phones only allow the basic channel for this AID.
                    channel = null;
                }
                if (channel == null) {
                    channel = session.openBasicChannel(hexToBytes(EUICC_AID));
                }
                if (channel == null) {
                    throw new IOException("无法打开 eUICC AID 通道（可能被 ARA-M 拒绝）");
                }

                byte[] response = channel.transmit(hexToBytes(GET_EID_APDU));
                String eid = nativeParseEid(response);
                if (eid != null && !eid.isEmpty()) {
                    return "EID = " + eid + "\n" + log;
                }
                return "未解析出 EID，APDU 响应: " + toHex(response) + "\n" + log;
            } finally {
                if (channel != null) {
                    try {
                        channel.close();
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
                if (session != null) {
                    try {
                        session.close();
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
            }
        }

        return "未检测到安全元件，请确认 eSIM 卡已插入卡槽 1。\n" + log;
    }

    private void append(String text) {
        statusView.append(text);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static byte[] hexToBytes(String hex) {
        if (hex.length() % 2 != 0) {
            throw new IllegalArgumentException("HEX 长度必须为偶数: " + hex);
        }
        byte[] result = new byte[hex.length() / 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return result;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format(Locale.ROOT, "%02X", b));
        }
        return builder.toString();
    }

    @Override
    protected void onDestroy() {
        if (seService != null) {
            try {
                seService.shutdown();
            } catch (Exception ignored) {
                // ignore
            }
            seService = null;
        }
        super.onDestroy();
    }
}
