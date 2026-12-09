package tw.plaintv.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Locale;

/**
 * 計時與排程：定時停止播放、鬧鐘、夜間模式、降低亮度。設定存在 tm_*。
 * 時間用 AlarmManager 排，時間到由 Receiver 處理（桌面不在前景也會執行）。
 * 夜間模式與降低亮度是蓋在所有畫面上的一層半透明色，要「顯示在其他應用程式上層」的權限。
 */
public final class Timers {
    private Timers() {
    }

    static final String K_STOP_AT = "tm_stop_at";
    static final String K_ALARM_ON = "tm_alarm_on", K_ALARM_H = "tm_alarm_h", K_ALARM_M = "tm_alarm_m",
            K_ALARM_REPEAT = "tm_alarm_repeat";
    static final String K_NIGHT = "tm_night", K_NIGHT_FROM = "tm_night_from", K_NIGHT_TO = "tm_night_to",
            K_NIGHT_LEVEL = "tm_night_level", K_DIM = "tm_dim";
    static final int[] STOP_MIN = {15, 30, 60, 90, 120};
    static final String[] REPEAT_NAMES = {"每天", "只響一次"};
    static final String[] NIGHT_NAMES = {"關", "一律開啟", "依時段"};
    static final String[] LEVEL_NAMES = {"弱", "中", "強"};
    private static final float[] LEVEL = {0.12f, 0.2f, 0.3f};
    static final int[] DIM_PCT = {0, 10, 20, 30, 40, 50};
    static final int ALARM_H_DEF = 7, NIGHT_FROM_DEF = 22, NIGHT_TO_DEF = 7, LEVEL_DEF = 1;
    /** 夜間模式疊上去的暖色 */
    private static final int NIGHT_RGB = 0xFF9A3C;

    private static final String ACTION_STOP = "tw.plaintv.launcher.action.STOP_PLAYBACK",
            ACTION_ALARM = "tw.plaintv.launcher.action.ALARM",
            ACTION_FILTER = "tw.plaintv.launcher.action.FILTER";
    /** 不能蓋在其他 App 上時，鬧鐘把桌面叫到前面，由桌面顯示提示 */
    static final String EXTRA_ALARM = "tw.plaintv.launcher.extra.ALARM";
    private static final long RING_MS = 60_000, NOTICE_MS = 10 * 60_000;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static View filter, notice;
    private static Ringtone ring;
    private static final Runnable STOP_RING = Timers::stopRing;
    private static final Runnable DISMISS = Timers::dismissNotice;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    /** 桌面啟動時：重開機會清掉 AlarmManager 的排程，重新排；並套用夜間模式與亮度 */
    static void restore(Context c) {
        long at = stopAt(c);
        if (at > 0) set(c, ACTION_STOP, at, true);
        else cancelStop(c);   // 設定被清掉（全部重設、還原）時，已經排好的鬧鐘也要取消
        scheduleAlarm(c);
        applyFilter(c);
    }

    private static boolean awake(Context c) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        return pm == null || pm.isInteractive();
    }

    // ---------- 定時停止播放 ----------

    /** 還沒到的停止時間；沒有設定時是 0 */
    static long stopAt(Context c) {
        long t = prefs(c).getLong(K_STOP_AT, 0);
        return t > System.currentTimeMillis() ? t : 0;
    }

    static int minutesLeft(long at) {
        return (int) Math.max(1, (at - System.currentTimeMillis() + 59_999) / 60_000);
    }

    static void startStop(Context c, int minutes) {
        long at = System.currentTimeMillis() + minutes * 60_000L;
        prefs(c).edit().putLong(K_STOP_AT, at).apply();
        set(c, ACTION_STOP, at, true);
    }

    static void cancelStop(Context c) {
        prefs(c).edit().remove(K_STOP_AT).apply();
        cancel(c, ACTION_STOP);
    }

    /** 時間到：送「暫停」給正在播放的 App，再回到桌面（多數影音 App 離開畫面也會停） */
    private static void stopPlayback(Context c) {
        prefs(c).edit().remove(K_STOP_AT).apply();
        if (!awake(c)) return;
        AudioManager am = c.getSystemService(AudioManager.class);
        long t = SystemClock.uptimeMillis();
        try {
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        } catch (Exception ignored) {
        }
        try {
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {
        }
    }

    // ---------- 鬧鐘 ----------

    static String alarmTime(SharedPreferences p) {
        return String.format(Locale.US, "%02d:%02d", p.getInt(K_ALARM_H, ALARM_H_DEF), p.getInt(K_ALARM_M, 0));
    }

    static void scheduleAlarm(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean(K_ALARM_ON, false)) {
            cancel(c, ACTION_ALARM);
            return;
        }
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, p.getInt(K_ALARM_H, ALARM_H_DEF));
        cal.set(Calendar.MINUTE, p.getInt(K_ALARM_M, 0));
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_MONTH, 1);
        set(c, ACTION_ALARM, cal.getTimeInMillis(), true);
    }

    private static void alarmFired(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getInt(K_ALARM_REPEAT, 0) == 1) p.edit().putBoolean(K_ALARM_ON, false).apply();
        scheduleAlarm(c);
        if (awake(c)) showAlarm(c);   // 電視待機時不響
    }

    /** 響鈴並顯示提示：能蓋在其他 App 上就直接蓋上去，不能就把桌面叫到前面顯示 */
    static void showAlarm(Context c) {
        final Context app = c.getApplicationContext();
        dismissNotice();
        startRing(app);
        if (Settings.canDrawOverlays(app)) {
            View v = noticeView(app, alarmTime(prefs(app)), true, Timers::dismissNotice);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.CENTER;
            lp.dimAmount = 0.5f;
            try {
                wm(app).addView(v, lp);
                notice = v;
                v.requestFocus();
                H.postDelayed(DISMISS, NOTICE_MS);
                return;
            } catch (Exception ignored) {
            }
        }
        try {
            app.startActivity(new Intent(app, MainActivity.class).putExtra(EXTRA_ALARM, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {
        }
    }

    /** 關掉鬧鐘提示與鈴聲 */
    static void dismissNotice() {
        H.removeCallbacks(DISMISS);
        stopRing();
        if (notice != null) {
            try {
                wm(notice.getContext()).removeView(notice);
            } catch (Exception ignored) {
            }
            notice = null;
        }
    }

    /** 鬧鐘提示：圖示、時間、「按任意鍵關閉」。framed：自己畫面板底色（蓋在其他 App 上時） */
    static View noticeView(Context c, String timeText, boolean framed, final Runnable close) {
        float d = c.getResources().getDisplayMetrics().density;
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Math.round(40 * d);
        v.setPadding(pad * 2, pad, pad * 2, pad);
        if (framed) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Overlay.PANEL_BG);
            bg.setCornerRadius(Overlay.RADIUS_DP * d);
            v.setBackground(bg);
        }
        ImageView icon = new ImageView(c);
        icon.setImageResource(R.drawable.ic_alarm);
        icon.setColorFilter(Overlay.TEXT);
        int is = Math.round(56 * d);
        v.addView(icon, new LinearLayout.LayoutParams(is, is));
        TextView t = new TextView(c);
        t.setText(timeText);
        t.setTextColor(Overlay.TEXT);
        t.setTextSize(80);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        // 直式 LinearLayout 預設子元件寬度是 MATCH_PARENT，外層是 WRAP_CONTENT 時會被擠窄，要明確給
        v.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView hint = new TextView(c);
        hint.setText("鬧鐘・按任意鍵關閉");
        hint.setTextColor(Overlay.MUTED);
        hint.setTextSize(20);
        v.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        v.setFocusable(true);
        // 按下的那一下吃掉、放開時關閉，底下的 App 收不到這個按鍵。
        // 要先收到按下：打開提示的那個按鍵（例如「測試」的 OK）放開時不算
        final boolean[] down = {false};
        v.setOnKeyListener((view, code, e) -> {
            if (e.getAction() == KeyEvent.ACTION_DOWN) down[0] = true;
            else if (e.getAction() == KeyEvent.ACTION_UP && down[0]) close.run();
            return true;
        });
        return v;
    }

    private static void startRing(Context c) {
        stopRing();
        Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        try {
            Ringtone r = RingtoneManager.getRingtone(c, u);
            if (r == null) r = RingtoneManager.getRingtone(c, Settings.System.DEFAULT_NOTIFICATION_URI);
            if (r == null) return;
            r.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if (Build.VERSION.SDK_INT >= 28) r.setLooping(true);
            r.play();
            ring = r;
            H.postDelayed(STOP_RING, RING_MS);
        } catch (Exception ignored) {
        }
    }

    static void stopRing() {
        H.removeCallbacks(STOP_RING);
        if (ring != null) {
            try {
                ring.stop();
            } catch (Exception ignored) {
            }
            ring = null;
        }
    }

    // ---------- 夜間模式、降低亮度 ----------

    static boolean nightNow(SharedPreferences p) {
        int mode = p.getInt(K_NIGHT, 0);
        if (mode == 1) return true;
        if (mode != 2) return false;
        int from = p.getInt(K_NIGHT_FROM, NIGHT_FROM_DEF), to = p.getInt(K_NIGHT_TO, NIGHT_TO_DEF);
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (from == to) return true;
        return from < to ? hr >= from && hr < to : hr >= from || hr < to;
    }

    /** 依時段時，下一個開始或結束的整點 */
    private static long nextBoundary(SharedPreferences p) {
        Calendar now = Calendar.getInstance();
        long best = Long.MAX_VALUE;
        for (int hr : new int[]{p.getInt(K_NIGHT_FROM, NIGHT_FROM_DEF), p.getInt(K_NIGHT_TO, NIGHT_TO_DEF)}) {
            Calendar c = (Calendar) now.clone();
            c.set(Calendar.HOUR_OF_DAY, hr);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            if (c.getTimeInMillis() <= now.getTimeInMillis()) c.add(Calendar.DAY_OF_MONTH, 1);
            best = Math.min(best, c.getTimeInMillis());
        }
        return best;
    }

    /** 依設定加上、調整或拿掉覆蓋層；依時段時排好下一次切換 */
    static void applyFilter(Context c) {
        Context app = c.getApplicationContext();
        SharedPreferences p = prefs(app);
        if (p.getInt(K_NIGHT, 0) == 2) set(app, ACTION_FILTER, nextBoundary(p), false);
        else cancel(app, ACTION_FILTER);
        int li = p.getInt(K_NIGHT_LEVEL, LEVEL_DEF), di = p.getInt(K_DIM, 0);
        float n = nightNow(p) ? LEVEL[li >= 0 && li < LEVEL.length ? li : LEVEL_DEF] : 0f;
        float d = DIM_PCT[di >= 0 && di < DIM_PCT.length ? di : 0] / 100f;
        // 先疊暖色、再疊黑色，合成一層：透明度 a，顏色是暖色乘上它在合成裡的比例
        float a = 1f - (1f - n) * (1f - d);
        if (a < 0.005f || !Settings.canDrawOverlays(app)) {
            removeFilter();
            return;
        }
        float k = n * (1f - d) / a;
        int color = Color.argb(Math.round(a * 255), Math.round(((NIGHT_RGB >> 16) & 0xFF) * k),
                Math.round(((NIGHT_RGB >> 8) & 0xFF) * k), Math.round((NIGHT_RGB & 0xFF) * k));
        if (filter == null) {
            View v = new View(app);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.setTitle("PlainTV filter");
            try {
                wm(app).addView(v, lp);
                filter = v;
            } catch (Exception e) {
                return;
            }
        }
        filter.setBackgroundColor(color);
    }

    private static void removeFilter() {
        if (filter == null) return;
        try {
            wm(filter.getContext()).removeView(filter);
        } catch (Exception ignored) {
        }
        filter = null;
    }

    // ---------- AlarmManager ----------

    private static WindowManager wm(Context c) {
        return (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
    }

    private static void set(Context c, String action, long at, boolean wake) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        try {
            am.setExactAndAllowWhileIdle(wake ? AlarmManager.RTC_WAKEUP : AlarmManager.RTC, at, pi(c, action));
        } catch (Exception ignored) {
        }
    }

    private static void cancel(Context c, String action) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        try {
            am.cancel(pi(c, action));
        } catch (Exception ignored) {
        }
    }

    private static PendingIntent pi(Context c, String action) {
        return PendingIntent.getBroadcast(c, 0, new Intent(action).setClass(c, Receiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** AlarmManager 時間到 */
    public static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (ACTION_STOP.equals(a)) stopPlayback(c);
            else if (ACTION_ALARM.equals(a)) alarmFired(c);
            else if (ACTION_FILTER.equals(a)) applyFilter(c);
        }
    }
}
