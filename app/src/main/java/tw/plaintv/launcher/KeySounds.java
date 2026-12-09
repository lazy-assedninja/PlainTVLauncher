package tw.plaintv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * 按鍵音效：只在這個桌面裡響，不用協助工具服務。
 * 「柔和」「清脆」是程式即時合成的短音（寫成 WAV 放在快取資料夾給 SoundPool 播），
 * 「電視內建」用電視內建的導覽音效。設定存在 ks_*。
 */
final class KeySounds {
    static final String K_ON = "ks_on", K_STYLE = "ks_style", K_VOL = "ks_vol";
    static final String[] STYLE_NAMES = {"柔和", "清脆", "電視內建"};
    static final int STYLE_SYSTEM = 2;
    static final String[] VOL_NAMES = {"小", "中", "大"};
    static final int VOL_DEF = 1;
    private static final float[] VOL = {0.3f, 0.6f, 1f};
    static final int NAV = 0, SELECT = 1, BACK = 2;
    private static final int RATE = 44100;

    private final Context ctx;
    private final AudioManager am;
    private SoundPool pool;
    private final int[] ids = new int[3];
    private int style = -1;
    private float vol;

    KeySounds(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
    }

    /** 照目前的設定準備音效；設定改了再呼叫一次 */
    void load(SharedPreferences p) {
        int s = p.getInt(K_STYLE, 0);
        int v = p.getInt(K_VOL, VOL_DEF);
        vol = VOL[v >= 0 && v < VOL.length ? v : VOL_DEF];
        if (s == style) return;
        style = s;
        release();
        if (s == STYLE_SYSTEM) return;
        pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        for (int k = 0; k < 3; k++) {
            // 檔名帶版本：改了合成參數就換版本號，不會播到舊的快取
            File f = new File(ctx.getCacheDir(), "ks1_" + s + "_" + k + ".wav");
            try {
                if (!f.exists()) writeWav(f, synth(s, k));
                ids[k] = pool.load(f.getPath(), 1);
            } catch (IOException e) {
                ids[k] = 0;
            }
        }
    }

    void release() {
        if (pool != null) pool.release();
        pool = null;
    }

    /**
     * 按鍵處理完之後呼叫：焦點真的移動了才響導覽音效；OK 鍵在可以按的元件上響選取音效；
     * 返回鍵只在有東西可以關（面板、對話框）時響。
     */
    void onKeyDown(int keyCode, int repeat, View before, View after, boolean canGoBack) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (after != null && after != before) play(NAV, keyCode);
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (repeat == 0 && before != null && before.isClickable()) play(SELECT, 0);
                break;
            case KeyEvent.KEYCODE_BACK:
                if (repeat == 0 && canGoBack) play(BACK, 0);
                break;
        }
    }

    /** 試聽（設定頁選了音色或音量時） */
    void preview() {
        play(NAV, KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    private void play(int kind, int keyCode) {
        if (style == STYLE_SYSTEM) {
            int fx;
            if (kind == NAV) {
                fx = keyCode == KeyEvent.KEYCODE_DPAD_UP ? AudioManager.FX_FOCUS_NAVIGATION_UP
                        : keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? AudioManager.FX_FOCUS_NAVIGATION_DOWN
                        : keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? AudioManager.FX_FOCUS_NAVIGATION_LEFT
                        : AudioManager.FX_FOCUS_NAVIGATION_RIGHT;
            } else if (kind == BACK && Build.VERSION.SDK_INT >= 30) {
                fx = AudioManager.FX_BACK;
            } else {
                fx = AudioManager.FX_KEY_CLICK;
            }
            // 帶音量的版本不看系統「音效」開關，所以系統音效關著也會響
            am.playSoundEffect(fx, vol);
            return;
        }
        if (pool != null && ids[kind] != 0) pool.play(ids[kind], vol, vol, 1, 0, 1f);
    }

    // ---------- 合成 ----------

    /**
     * 柔和：低一點的正弦波、衰減慢；清脆：高頻加泛音、很短。
     * 選取比導覽稍長、往上兩個音；返回往下滑。
     */
    private static short[] synth(int style, int kind) {
        boolean soft = style == 0;
        double ms, f0, f1, tau, amp;
        if (kind == NAV) {
            ms = soft ? 70 : 30;
            f0 = f1 = soft ? 740 : 2100;
            tau = soft ? 0.016 : 0.005;
            amp = soft ? 0.42 : 0.30;
        } else if (kind == SELECT) {
            ms = soft ? 130 : 60;
            f0 = soft ? 660 : 1600;
            f1 = soft ? 990 : 2400;
            tau = soft ? 0.030 : 0.012;
            amp = soft ? 0.40 : 0.30;
        } else {
            ms = soft ? 110 : 50;
            f0 = soft ? 620 : 1700;
            f1 = soft ? 440 : 1150;
            tau = soft ? 0.028 : 0.010;
            amp = soft ? 0.40 : 0.30;
        }
        int n = (int) (RATE * ms / 1000);
        short[] out = new short[n];
        double phase = 0, phase2 = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double x = (double) i / n;
            double f;
            if (kind == SELECT) f = x < 0.4 ? f0 : f1;   // 兩個音
            else f = f0 + (f1 - f0) * x;                  // 滑音（導覽是同一個音）
            phase += 2 * Math.PI * f / RATE;
            phase2 += 2 * Math.PI * f * 2 / RATE;
            double s = Math.sin(phase) + (soft ? 0.12 : 0.35) * Math.sin(phase2);
            double t0 = kind == SELECT && x >= 0.4 ? t - 0.4 * ms / 1000 : t;   // 第二個音重新起音
            double attack = Math.min(1, t0 / 0.002);                  // 2ms 起音，避免爆音
            double env = attack * Math.exp(-t0 / tau);
            double tail = Math.min(1, (n - i) / (RATE * 0.004));     // 最後 4ms 收到 0
            out[i] = (short) Math.round(Math.max(-1, Math.min(1, s * env * tail * amp)) * 32767);
        }
        return out;
    }

    private static void writeWav(File f, short[] pcm) throws IOException {
        int data = pcm.length * 2;
        byte[] b = new byte[44 + data];
        put(b, 0, "RIFF");
        le32(b, 4, 36 + data);
        put(b, 8, "WAVEfmt ");
        le32(b, 16, 16);
        le16(b, 20, 1);          // PCM
        le16(b, 22, 1);          // 單聲道
        le32(b, 24, RATE);
        le32(b, 28, RATE * 2);
        le16(b, 32, 2);
        le16(b, 34, 16);
        put(b, 36, "data");
        le32(b, 40, data);
        for (int i = 0; i < pcm.length; i++) le16(b, 44 + i * 2, pcm[i]);
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(b);
        }
        if (!tmp.renameTo(f)) throw new IOException("rename");
    }

    private static void put(byte[] b, int at, String s) {
        for (int i = 0; i < s.length(); i++) b[at + i] = (byte) s.charAt(i);
    }

    private static void le16(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
    }

    private static void le32(byte[] b, int at, int v) {
        le16(b, at, v);
        le16(b, at + 2, v >> 16);
    }
}
