package tw.plaintv.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityOptions;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

public class MainActivity extends Activity {

    // 已知 App 的分類與排序（越前面越靠左）
    private static final List<String> STREAM = Arrays.asList(
            "com.netflix.ninja",
            "com.google.android.youtube.tv",
            "com.disney.disneyplus",
            "com.amazon.amazonvideo.livingroom",
            "com.taiwanmobile.myVideotv",
            "hami.androidtv",
            "com.js.litv.home",
            "com.chocolabs.app.chocotv.tv",
            "com.catchplay.asiaplay.tv",
            "net.fetnet.fetvod.tv",
            "com.kktv.kktv.tv",
            "com.linecorp.linetv.tv",
            "com.iqiyi.i18n.tv",
            "com.vuclip.viu",
            "tv.twitch.android.app",
            "com.google.android.videos");
    private static final List<String> MUSIC = Arrays.asList(
            "com.google.android.youtube.tvmusic",
            "com.spotify.tv.android",
            "com.skysoft.kkbox.android",
            "com.apple.android.music",
            "com.xiaomi.mimusic2");
    /** 不放在首頁的 App：工廠測試程式、語音助理與設定精靈。其他桌面另外用 otherLaunchers() 判斷 */
    private static final Set<String> HIDDEN = new HashSet<>(Arrays.asList(
            "com.duokan.factorytest",
            "fusion.android.tv.demo",
            "mediatek.factorymenu.ui",
            "com.google.android.tv.assistant",
            "com.google.android.tungsten.setupwraith"));

    /** 原圖示不好看（太小、模糊、和其他 App 風格差太多）的 App，改用 res/drawable 裡的自製圖示 */
    private static final Map<String, Integer> ICON_OVERRIDE = new HashMap<>();
    static {
        ICON_OVERRIDE.put("com.android.tv.settings", R.drawable.icon_settings);
        ICON_OVERRIDE.put("com.xiaomi.gtv.settings", R.drawable.icon_settings);
        ICON_OVERRIDE.put("com.google.android.tv.remote.service", R.drawable.icon_remote);
    }

    private static final String[] CATEGORY_NAMES = {"串流影音", "音樂", "遊戲", "電視與工具"};
    private static final int CAT_STREAM = 0, CAT_MUSIC = 1, CAT_GAME = 2, CAT_TOOLS = 3;

    // 列的順序與開關：rows 是列代號的順序（cw 繼續觀看、rc 推薦、fav 常用、lt 直播電視、in 輸入來源、
    // c0～c3 分類列、u1… 自訂列）。分類列可以刪（記在 rows_del），「電視與工具」（c3）不能刪，
    // 放不進任何列的 App 都放這裡。被移到別列的 App 記在 app_rows（「pkg=列;…」），其餘照自動分類即時算，
    // 所以之後新裝的 App 會自己進對應的分類列
    private static final String K_ROWS = "rows", K_ROWS_DEL = "rows_del", K_ROWS_SEQ = "rows_seq",
            K_APP_ROWS = "app_rows";
    private static final String DEFAULT_ROWS = "cw,rc,fav,c0,c1,c2,c3,lt,in";
    private static final String TOOLS_ROW = "c3";
    private static final String[] APP_ARR_NAMES = {"多排（全部列出）", "一排（左右捲）"};
    private static final int[] APP_PER_ROW_OPTIONS = {4, 5, 6, 7};

    // 版面比例：一排 5 個 App、一排 3 張「繼續觀看」卡
    private static final int APPS_PER_ROW = 5;
    /** 媒體卡列（繼續觀看、推薦）：設定項目相同，存在「代號_項目」 */
    private static final class MediaRow {
        final String kp, name, maxHint;
        final boolean defShow;
        final int icon;

        MediaRow(String kp, String name, boolean defShow, int icon, String maxHint) {
            this.kp = kp;
            this.name = name;
            this.defShow = defShow;
            this.icon = icon;
            this.maxHint = maxHint;
        }

        String k(String item) {
            return kp + "_" + item;
        }
    }

    private static final MediaRow CW = new MediaRow("cw", "繼續觀看", true, R.drawable.ic_play_circle,
            "最多顯示幾個節目，最近看的排前面");
    private static final MediaRow RC = new MediaRow("rc", "推薦", false, R.drawable.ic_recommend,
            "最多顯示幾個節目，各 App 的推薦輪流排");
    private static final int[] MEDIA_MAX_OPTIONS = {5, 10, 15, 20};
    // 直播電視列、輸入來源列：預設關，列名預設開
    private static final String K_LT_SHOW = "lt_show", K_LT_NAME = "lt_name",
            K_IN_SHOW = "in_show", K_IN_NAME = "in_name";
    private static final int MAX_LIVE = 50;
    private static final int[] MEDIA_PER_ROW_OPTIONS = {2, 3, 4, 5};

    // READ_EPG_DATA 是一般權限（安裝即給），只能讀自己的資料；
    // 要讀其他 App 發布的 Watch Next，TvProvider 檢查的是這個執行時權限
    private static final String PERM_EPG = "android.permission.READ_TV_LISTINGS";
    private static final int REQ_EPG = 7;
    private static final String PREFS = "launcher";
    private static final String KEY_FAVS = "favorites";
    // 常用列的設定
    private static final String K_FAV_SHOW = "fav_show", K_FAV_PIN = "fav_pin", K_FAV_PIN_ROWS = "fav_pin_rows",
            K_FAV_SORT = "fav_sort", K_FAV_PLUS = "fav_plus", K_FAV_NAME = "fav_name", K_FAV_ARR = "fav_arr",
            K_FAV_ALIGN = "fav_align", K_FAV_BG = "fav_bg", K_FAV_SHAPE = "fav_shape", K_FAV_TINT = "fav_tint",
            K_FAV_TINT_COLOR = "fav_tint_color", K_FAV_FIT = "fav_fit", K_LAST_USED = "last_used";
    private static final String[] FAV_SORT_NAMES = {"名稱", "最近使用", "手動"};
    private static final String[] FAV_ARR_NAMES = {"多排", "一排", "直排"};
    private static final String[] FAV_SHAPE_NAMES = {"大圓角", "膠囊", "中圓角", "小圓角"};
    private static final int FAV_SORT_MANUAL = 2, FAV_ARR_SINGLE = 1;
    private static final String KEY_EPG_ASKED = "epg_asked";
    /** 待完成的設定第一次自動打開過了 */
    private static final String K_SETUP_SEEN = "setup_seen";
    /** 開機自動開啟：auto_mode 0 不開、1 上次開的 App、2 指定 App（auto_pkg）；auto_boot 是處理過的開機次數 */
    private static final String K_AUTO_MODE = "auto_mode", K_AUTO_PKG = "auto_pkg", K_AUTO_BOOT = "auto_boot";

    // 狀態列設定（右上角膠囊）
    private static final String K_SB_SHOW = "sb_show", K_SB_ALIGN = "sb_align", K_SB_24H = "sb_24h",
            K_SB_BG = "sb_bg", K_SB_SHAPE = "sb_shape", K_SB_TINT = "sb_tint",
            K_SB_TINT_COLOR = "sb_tint_color", K_SB_FOCUS_ALL = "sb_f_all";
    /** 顯示內容：id、名稱、預設是否顯示（時間和齒輪一定顯示） */
    private static final String[][] SB_CONTENT = {
            {"date", "日期", "0"}, {"ampm", "上午／下午", "1"}, {"net", "網路", "1"},
            {"bt", "藍牙", "0"}, {"allapps", "全部 App", "0"}};
    private static final int[] SB_CONTENT_ICONS = {
            R.drawable.ic_calendar, R.drawable.ic_schedule, R.drawable.ic_wifi,
            R.drawable.ic_bluetooth, R.drawable.ic_apps};
    /** 只在選到時出現（個別）：id、名稱 */
    private static final String[][] SB_FOCUS = {
            {"time", "時間"}, {"date", "日期"}, {"net", "網路"}, {"bt", "藍牙"},
            {"allapps", "全部 App"}, {"gear", "齒輪"}};
    private static final int[] SB_FOCUS_ICONS = {
            R.drawable.ic_schedule, R.drawable.ic_calendar, R.drawable.ic_wifi, R.drawable.ic_bluetooth,
            R.drawable.ic_apps, R.drawable.ic_settings};
    private static final String[] SB_ALIGN_NAMES = {"靠左", "置中", "靠右"};
    private static final String[] SB_SHAPE_NAMES = {"膠囊", "大圓角", "中圓角", "小圓角"};
    private static final String[] SB_TINT_NAMES = {"標準（同卡片）", "選取顏色", "深色", "自訂顏色"};
    /** 背景自訂顏色的預設色：都是偏暗的顏色，上面的白字才看得清楚 */
    private static final int[] TINT_PRESETS = {
            0xFF262626, 0xFF1F2A44, 0xFF27405E, 0xFF1E4D4A, 0xFF2E4A2A, 0xFF4A3A1E, 0xFF4E2430, 0xFF3B2A55};

    private static final int DARK_ICON = 0xFF12303A, DARK_TEXT = 0xFF1C1C1E;

    // 外觀設定
    private static final String K_UI_BG = "ui_bg", K_UI_BG_ANIM = "ui_bg_anim", K_UI_MODE = "ui_mode",
            K_UI_TEXT = "ui_text", K_UI_TEXT_COLOR = "ui_text_color", K_UI_SYM = "ui_sym",
            K_UI_SYM_COLOR = "ui_sym_color", K_UI_FOCUS = "ui_focus", K_UI_FOCUS_COLOR = "ui_focus_color",
            K_UI_ZOOM = "ui_zoom", K_UI_MEDIA_ZOOM = "ui_media_zoom", K_UI_GLOW = "ui_glow",
            K_UI_OUTLINE = "ui_outline", K_UI_LAUNCH = "ui_launch", K_UI_SLIDE = "ui_slide",
            K_UI_LABELS = "ui_labels";
    private static final String[] UI_MODE_NAMES = {"跟著電視設定", "淺色", "深色"};
    private static final int UI_MODE_DARK = 2;
    private static final String[] UI_TEXT_NAMES = {"自動", "自訂顏色"};
    private static final String[] UI_SYM_NAMES = {"跟著文字", "自訂顏色"};
    private static final String[] UI_FOCUS_NAMES = {"白色", "自訂顏色"};
    private static final int[] MEDIA_ZOOM = {0, 3, 6, 9, 12};
    private static final int MEDIA_ZOOM_DEFAULT = 2;
    private static final String[] OUTLINE_NAMES = {"標準", "粗", "不顯示"};
    private static final String[] LAUNCH_NAMES = {"系統預設", "從卡片放大", "淡入"};
    /** 背景的預設色：黑、深灰、幾個很暗的顏色，最後一個是淺灰（搭配亮色） */
    private static final int[] BG_PRESETS = {
            0xFF000000, 0xFF1C1C1E, 0xFF0B1626, 0xFF0B2222, 0xFF10200F, 0xFF22102A, 0xFF2A0F16, 0xFFE5E5EA};
    /** 文字、符號、焦點色的預設色 */
    private static final int[] FG_PRESETS = {
            0xFFFFFFFF, 0xFFBDBDBD, 0xFF1C1C1E, 0xFF80D8FF, 0xFF64FFDA, 0xFFFFE57F, 0xFFFF9E80, 0xFFEA80FC};
    /** 「顯示 App 名稱」時卡片下面那一行的高度 */
    private static final int LABEL_DP = 30;
    private static final String[] BG_NAMES = {"黑色", "深灰", "深藍", "深青", "深綠", "深紫", "酒紅", "淺灰"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> posterCache = new LruCache<>(16);

    private SharedPreferences prefs;
    private ScrollView scroll;
    private LinearLayout pageBox, headerSlot, continueSlot, recommendSlot, dockSlot, liveSlot, inputsSlot;
    /** 分類列與自訂列各自的容器（列代號 → 容器） */
    private final Map<String, LinearLayout> appSlots = new HashMap<>();
    private Overlay overlay;   // 設定面板、App 選單、對話框
    private int sidePad, gap, dockPad, contentW, cardW, cardH, dockW, dockH;

    private List<AppEntry> apps = new ArrayList<>();
    private final Map<String, AppEntry> appMap = new HashMap<>();
    private boolean appsDirty = true;
    private boolean resumed = false;
    private boolean focusPending = true;
    /** 螢幕保護畫面（沒顯示時是 null）；關掉它的那個按鍵放開時也要吃掉 */
    private Saver saver;
    private int swallowKey = -1;
    private final Runnable idleRun = this::showSaver;
    /** 從「顯示在其他應用程式上層」的權限畫面回來時，重畫面板並套用夜燈 */
    private boolean refreshOnResume;
    /** 鬧鐘把桌面叫到前面：回到前景時顯示提示 */
    private boolean alarmPending;

    // 狀態列會即時更新的元件（沒顯示的為 null）
    private LinearLayout sbPill;
    private ImageView pillNet, pillBt;
    private final List<View> sbHideViews = new ArrayList<>();   // 「只在選到時出現」的元件
    private boolean sbFocused;
    /** 常用列依「最近使用」排序時，從 App 回來要重排 */
    private boolean dockDirty;
    /** 常用列「固定在畫面底部」時加了上邊距的那一列 */
    private View pinView, pinNext;
    /** 狀態列上用中文格式的日期、上午／下午：{TextView, SimpleDateFormat}，每分鐘更新 */
    private final List<Object[]> sbTicks = new ArrayList<>();
    private final Runnable sbTick = new Runnable() {
        @Override
        public void run() {
            handler.removeCallbacks(this);
            if (sbTicks.isEmpty()) return;
            Date now = new Date();
            for (Object[] t : sbTicks) ((TextView) t[0]).setText(((SimpleDateFormat) t[1]).format(now));
            handler.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 50);
        }
    };

    private ConnectivityManager cm;

    // 外觀：背景色與由它算出來的底色（loadTheme）
    // surface 直接放在背景上，raised 放在 surface 上；暗色時是半透明白疊在背景上的顏色
    // （背景純黑時就是原本的 #262626、#404040），亮色時白色疊得更多
    private int bg = Color.BLACK, surface = 0xFF262626, raised = 0xFF404040, focusC = Color.WHITE;
    private boolean lightUi, zoomOn = true, glowOn, labelsOn;
    private int outline;
    private Integer textC, symC;   // 自訂的文字、符號顏色（null = 自動）
    private ColorDrawable bgDrawable;
    private ValueAnimator bgAnim;

    private static class AppEntry {
        String pkg;
        String label;
        Bitmap icon;   // 卡片大小的滿版圖示（renderTile）
        Intent launch;
        int category;
        int rank;
    }

    private static class WatchItem {
        long id;
        String pkg, title, poster, thumb, intentUri;
        boolean posterPortrait;
        long position, duration, engaged;
    }

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // 解除安裝（不是更新時的先移除再裝）：把它從各處的設定裡拿掉
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) && intent.getData() != null) {
                forgetApp(intent.getData().getSchemeSpecificPart());
            }
            appsDirty = true;
            if (resumed) reloadApps();
        }
    };

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBt();
        }
    };

    private final ConnectivityManager.NetworkCallback netCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) { handler.post(MainActivity.this::updateNet); }

        @Override
        public void onLost(Network network) { handler.post(MainActivity.this::updateNet); }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            handler.post(MainActivity.this::updateNet);
        }
    };

    // ---------- 生命週期 ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        prefs.edit().remove("widgets").apply();   // 舊版的「小工具列」設定，已拿掉
        loadTheme();
        bgDrawable = new ColorDrawable(bg);
        getWindow().setBackgroundDrawable(bgDrawable);
        computeSizes();
        buildUi();
        renderHeader();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packageReceiver, f);

        IntentFilter bt = new IntentFilter();
        bt.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        bt.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
        registerReceiver(btReceiver, bt);

        cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        try { cm.registerDefaultNetworkCallback(netCallback); } catch (Exception ignored) { }

        // 狀態列「只在選到時出現」：焦點進出狀態列時顯示或收起
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener(
                (oldFocus, newFocus) -> {
                    onSbFocusChanged(newFocus);
                    quietClick(newFocus);
                });

        Timers.restore(this);
        updateKeySounds();
        alarmPending = getIntent().getBooleanExtra(Timers.EXTRA_ALARM, false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(packageReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(btReceiver); } catch (Exception ignored) { }
        try { cm.unregisterNetworkCallback(netCallback); } catch (Exception ignored) { }
        handler.removeCallbacksAndMessages(null);
        io.shutdownNow();
        if (keySounds != null) keySounds.release();
        stopShare();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 離開桌面時把分享畫面和網頁關掉
        if (share != null) overlay.close(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        final Context app = getApplicationContext();
        try {
            io.execute(() -> Backup.autoIfDue(app, prefs));
        } catch (Exception ignored) {
        }
        if (appsDirty) reloadApps();
        else if (dockDirty) renderDock(null);
        dockDirty = false;
        refreshMedia();
        updateNet();
        updateBt();
        sbTick.run();
        if (focusPending) {
            focusPending = false;
            handler.post(this::focusDefault);
        }
        if (refreshOnResume) {
            refreshOnResume = false;
            Timers.applyFilter(this);
            if (overlay.isShowing()) overlay.refresh();
        }
        armSaver();
        if (alarmPending) {
            alarmPending = false;
            handler.post(this::showAlarmDialog);
            return;
        }
        if (autostart()) return;
        if (!prefs.getBoolean(K_SETUP_SEEN, false)) {
            prefs.edit().putBoolean(K_SETUP_SEEN, true).apply();
            if (setupDone() < SETUP_STEPS) handler.post(() -> overlay.showPage(Overlay.of(this::setupPage)));
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacks(sbTick);
        hideSaver();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // 按 HOME 回到桌面：關掉面板、回到最上面
        hideSaver();
        overlay.close(false);
        // 桌面本來就在前景時，onNewIntent 之後不一定會再呼叫 onResume，直接顯示
        if (intent.getBooleanExtra(Timers.EXTRA_ALARM, false)) {
            if (resumed) handler.post(this::showAlarmDialog);
            else alarmPending = true;
        }
        if (resumed) focusDefault();
        else focusPending = true;
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // 亮暗「跟著系統」：系統切換深色模式時跟著換（manifest 有 uiMode，不會重建 Activity）
        if (prefs.getInt(K_UI_MODE, UI_MODE_DARK) == 0) themeChanged();
    }

    @Override
    public void onBackPressed() {
        // 面板開著：回上一頁或關閉；主畫面捲到下面或選到別的卡片時，回到第一個卡片
        if (overlay.isShowing()) overlay.back();
        else if (!homeAtStart()) focusDefault();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean volume = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE;
        if (saver != null && !volume) {
            // 按任何鍵只關掉螢幕保護，這個按鍵不再往下傳
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                swallowKey = code;
                hideSaver();
            }
            return true;
        }
        if (swallowKey != -1 && code == swallowKey) {
            if (e.getAction() == KeyEvent.ACTION_UP) swallowKey = -1;
            return true;
        }
        if (keySounds != null && e.getAction() == KeyEvent.ACTION_DOWN) {
            final View before = getCurrentFocus();
            final boolean canGoBack = overlay.isShowing() || (code == KeyEvent.KEYCODE_BACK && !homeAtStart());
            boolean r = super.dispatchKeyEvent(e) || moveFocusQuietly(e);
            // 焦點可能在這個事件處理完之後才移動（例如回傳 false 交給系統），所以等處理完再比對
            final KeySounds ks = keySounds;
            final int repeat = e.getRepeatCount();
            getWindow().getDecorView().post(() -> ks.onKeyDown(code, repeat, before, getCurrentFocus(), canGoBack));
            return r;
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------- 備份與設定檔 ----------

    private ShareServer share;

    private String backupSummary() {
        long t = Backup.latest(this);
        return t == 0 ? "還沒有備份" : "上次 " + new SimpleDateFormat("M月d日 HH:mm", Locale.TAIWAN).format(new Date(t));
    }

    private Overlay.Page backupPage() {
        final boolean auto = Backup.autoOn(prefs);
        Overlay.Page p = new Overlay.Page("備份與還原")
                .row(R.drawable.ic_backup, "立即備份", null, Overlay.T_NONE, () -> {
                    try {
                        Backup.save(this, prefs, Backup.MANUAL);
                        Toast.makeText(this, "已備份", Toast.LENGTH_SHORT).show();
                    } catch (IOException e) {
                        Toast.makeText(this, "備份失敗", Toast.LENGTH_SHORT).show();
                    }
                    overlay.refresh();
                })
                .toggle(R.drawable.ic_history, "每天自動備份", auto, () -> {
                    setPref(Backup.K_AUTO, !auto);
                    overlay.refresh();
                })
                .sub("設定沒變的話不另外存");
        if (auto) {
            p.row(R.drawable.ic_history, "保留份數", Backup.KEEP_NAMES[keepIndex()], Overlay.T_MORE,
                    () -> overlay.push(Overlay.of(() -> choicePage("保留份數", Backup.KEEP_NAMES, keepIndex(),
                            v -> setPref(Backup.K_KEEP, v)))))
                    .sub("只算自動備份；調少時，多出來的舊備份到下次備份時刪掉");
        }
        p.section("還原");
        List<File> files = Backup.list(this);
        if (files.isEmpty()) p.row(R.drawable.ic_info, "還沒有備份", null, Overlay.T_NONE, null);
        SimpleDateFormat fmt = new SimpleDateFormat("M月d日 HH:mm", Locale.TAIWAN);
        for (int i = 0; i < Math.min(files.size(), 60); i++) {
            final File f = files.get(i);
            String kind = Backup.kindName(f);
            p.row(R.drawable.ic_restart, fmt.format(new Date(f.lastModified())), kind, Overlay.T_MORE,
                    () -> overlay.push(Overlay.of(() -> restorePage(f))));
            if ("檔案".equals(kind)) p.sub(f.getName());
        }
        String dir = Backup.dir(this).getPath();
        int at = dir.indexOf("/Android/");
        p.row(R.drawable.ic_folder, "備份資料夾", null, Overlay.T_NONE, null)
                .sub((at >= 0 ? dir.substring(at + 1) : dir) + "（用 ADB 放進去的設定檔也會列在上面）");
        return p;
    }

    private int keepIndex() {
        int i = prefs.getInt(Backup.K_KEEP, Backup.KEEP_DEF);
        return i >= 0 && i < Backup.KEEP_NAMES.length ? i : Backup.KEEP_DEF;
    }

    private Overlay.Page restorePage(final File f) {
        return new Overlay.Page("還原這份備份？")
                .row(R.drawable.ic_close, "取消", null, Overlay.T_NONE, overlay::back)
                .row(R.drawable.ic_restart, "還原", null, Overlay.T_NONE, () -> {
                    try {
                        restoreJson(Backup.read(f));
                    } catch (IOException e) {
                        Toast.makeText(this, "讀不到這份備份", Toast.LENGTH_SHORT).show();
                    }
                })
                .sub("目前的設定會先另存一份「還原前」的備份；還原後桌面會重新啟動");
    }

    /** 用設定檔取代目前的設定：先另存「還原前」的備份，再重新啟動桌面 */
    private void restoreJson(String json) {
        Map<String, Object> m;
        try {
            m = Backup.parse(this, json);
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Backup.save(this, prefs, Backup.BEFORE);
        } catch (IOException e) {
            Toast.makeText(this, "沒辦法先備份目前的設定，沒有還原", Toast.LENGTH_LONG).show();
            return;
        }
        Backup.apply(prefs, m);
        restartLauncher();
    }

    /** 重新啟動桌面（整個程式重開） */
    private void restartLauncher() {
        startActivity(Intent.makeRestartActivityTask(new ComponentName(this, MainActivity.class)));
        Runtime.getRuntime().exit(0);
    }

    private Overlay.Page setupFilePage() {
        return new Overlay.Page("用手機匯出／匯入")
                .row(R.drawable.ic_download, "匯出到手機", null, Overlay.T_MORE, () -> showShare(false))
                .sub("用手機掃 QR Code，下載這台電視的桌面設定")
                .row(R.drawable.ic_upload, "從手機匯入", null, Overlay.T_MORE, () -> showShare(true))
                .sub("用手機上傳之前下載的設定檔");
    }

    /** 分享畫面：開臨時網頁、顯示 QR Code 與網址；關掉畫面網址就失效 */
    private void showShare(final boolean upload) {
        String ip = ShareServer.lanAddress(this);
        if (ip == null) {
            Toast.makeText(this, "電視沒有連上網路", Toast.LENGTH_SHORT).show();
            return;
        }
        final Deque<Overlay.Page> snap = overlay.snapshot();
        final Runnable reopen = () -> {
            stopShare();
            overlay.close(false);
            if (!restoreFocus("bar:gear")) focusDefault();
            overlay.reopen(snap);
        };
        final ShareServer srv = new ShareServer(this, upload, () -> Backup.export(this, prefs), json -> {
            reopen.run();
            overlay.push(Overlay.of(() -> importPage(json)));
        });
        int port;
        try {
            port = srv.start();
        } catch (IOException e) {
            Toast.makeText(this, "沒辦法開啟分享", Toast.LENGTH_SHORT).show();
            return;
        }
        stopShare();
        share = srv;
        String url = "http://" + ip + ":" + port + "/" + srv.token + "/";

        LinearLayout box = box(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int in = dp(Overlay.INSET_DP);
        box.setPadding(in, in, in, in);
        TextView title = overlay.text(22, Overlay.TEXT, true);
        title.setText(upload ? "從手機匯入" : "匯出到手機");
        box.addView(title, wrap());
        TextView hint = overlay.text(15, Overlay.MUTED, false);
        hint.setText(upload ? "用手機掃描，打開網頁上傳設定檔" : "用手機掃描，打開網頁下載設定檔");
        LinearLayout.LayoutParams lp = wrap();
        lp.topMargin = dp(6);
        box.addView(hint, lp);
        int module = Math.max(2, dp(220) / (ShareServer.qrBitmap(url, 1).getWidth()));
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(ShareServer.qrBitmap(url, module));
        qr.setPadding(dp(4), dp(4), dp(4), dp(4));
        qr.setBackground(overlay.pill(Color.WHITE, dp(16)));
        qr.setClipToOutline(true);   // QR 圖的方角不要超出圓角
        lp = wrap();
        lp.topMargin = dp(20);
        box.addView(qr, lp);
        TextView link = overlay.text(16, Overlay.TEXT, false);
        link.setText(url);
        lp = wrap();
        lp.topMargin = dp(16);
        box.addView(link, lp);
        TextView note = overlay.text(13, Overlay.MUTED, false);
        note.setGravity(Gravity.CENTER);
        note.setText("手機要和電視連同一個網路；關掉這個畫面後網址就失效");
        lp = wrap();
        lp.topMargin = dp(6);
        box.addView(note, lp);
        TextView done = doneButton();
        done.setText("關閉");
        done.setOnClickListener(v -> reopen.run());
        lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(Overlay.ROW_DP));
        lp.topMargin = dp(20);
        box.addView(done, lp);
        overlay.showDialog(box, dp(520), reopen);
        overlay.onDialogGone(this::stopShare);   // 按 HOME、被鬧鐘對話框取代時也要把網頁關掉
        done.requestFocus();
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void stopShare() {
        if (share != null) share.stop();
        share = null;
    }

    private Overlay.Page importPage(final String json) {
        return new Overlay.Page("匯入設定？")
                .row(R.drawable.ic_close, "取消", null, Overlay.T_NONE, overlay::back)
                .row(R.drawable.ic_upload, "匯入", null, Overlay.T_NONE, () -> {
                    try {
                        Backup.write(this, prefs, json, Backup.IMPORT);   // 留一份，之後也能從備份還原
                    } catch (IOException ignored) {
                    }
                    restoreJson(json);
                })
                .sub("目前的設定會先另存一份「還原前」的備份；匯入後桌面會重新啟動");
    }

    // ---------- 工具 ----------

    private boolean adbOn() {
        return Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
    }

    /** ADB：開關狀態、連線指令、這個桌面常用的指令、其他桌面的套件名 */
    private Overlay.Page adbPage() {
        final boolean on = adbOn();
        String ip = ShareServer.lanAddress(this);
        String pkg = getPackageName();
        Overlay.Page p = new Overlay.Page("ADB 指令")
                .row(R.drawable.ic_developer, "USB 偵錯", on ? "已開啟" : "未開啟", Overlay.T_EXTERNAL, () -> {
                    overlay.close(false);
                    openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
                })
                .sub(on ? "在開發人員選項裡" : "在開發人員選項裡打開；沒有開發人員選項時，到「關於」連按版本號碼 7 次")
                .row(R.drawable.ic_wifi, "從電腦連線", null, Overlay.T_NONE, null)
                .sub(ip == null ? "電視沒有連上網路" : "adb connect " + ip + ":5555")
                .section("常用指令");
        cmdRow(p, "允許顯示在其他 App 上層", "adb shell appops set " + pkg + " SYSTEM_ALERT_WINDOW allow");
        cmdRow(p, "設為系統螢幕保護程式",
                "adb shell settings put secure screensaver_components " + pkg + "/.SaverDream");
        cmdRow(p, "允許讀取電視節目資料", "adb shell pm grant " + pkg + " android.permission.READ_TV_LISTINGS");
        cmdRow(p, "把設定檔放進備份資料夾", "adb push 設定檔.json /sdcard/Android/data/" + pkg + "/files/backups/");
        cmdRow(p, "停用其他桌面", "adb shell pm disable-user --user 0 套件名");
        cmdRow(p, "恢復停用的桌面", "adb shell pm enable 套件名");
        p.section("這台電視上的其他桌面");
        List<ResolveInfo> homes = otherLaunchers();
        for (ResolveInfo ri : homes) {
            p.row(R.drawable.ic_home, String.valueOf(ri.loadLabel(getPackageManager())), null, Overlay.T_NONE, null)
                    .sub(ri.activityInfo.packageName);
        }
        if (homes.isEmpty()) p.row(R.drawable.ic_home, "沒有其他啟用中的桌面", null, Overlay.T_NONE, null);
        return p;
    }

    /**
     * 這台電視上其他啟用中的桌面（不含本桌面）。優先順序是負的是系統的備用畫面
     * （例如設定裡的 FallbackHome），不算桌面，也不能停用
     */
    private List<ResolveInfo> otherLaunchers() {
        List<ResolveInfo> out = new ArrayList<>();
        for (ResolveInfo ri : getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
            if (ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName) || ri.priority < 0) continue;
            out.add(ri);
        }
        return out;
    }

    private void cmdRow(Overlay.Page p, String label, String cmd) {
        p.row(R.drawable.ic_terminal, label, null, Overlay.T_NONE, null).sub(cmd);
    }

    private Overlay.Page resetAllPage() {
        return new Overlay.Page("重設所有桌面設定？")
                .row(R.drawable.ic_close, "取消", null, Overlay.T_NONE, overlay::back)
                .row(R.drawable.ic_reset_all, "重設", null, Overlay.T_NONE, this::resetAll)
                .sub("所有桌面設定回到剛安裝時的樣子（常用與各分類、外觀、頂端狀態列、螢幕保護程式、定時與鬧鐘、夜燈等）。"
                        + "重設前會先另存一份備份，之後可以在「備份與還原」裡還原；備份不會刪");
    }

    private void resetAll() {
        try {
            Backup.save(this, prefs, Backup.BEFORE);
        } catch (IOException e) {
            Toast.makeText(this, "沒辦法先備份目前的設定，沒有重設", Toast.LENGTH_LONG).show();
            return;
        }
        Timers.cancelStop(this);
        SharedPreferences.Editor ed = prefs.edit();
        for (String k : prefs.getAll().keySet()) {
            // 開機次數留著，免得「開機自動開啟」在這次開機又開一次；自動備份的時間也留著
            if (!K_AUTO_BOOT.equals(k) && !Backup.K_LAST_AUTO.equals(k)) ed.remove(k);
        }
        ed.commit();
        restartLauncher();
    }

    // ---------- 按鍵音效 ----------

    private KeySounds keySounds;

    /** 照設定建立或釋放按鍵音效 */
    private void updateKeySounds() {
        if (prefs.getBoolean(KeySounds.K_ON, false)) {
            if (keySounds == null) keySounds = new KeySounds(this);
            keySounds.load(prefs);
        } else if (keySounds != null) {
            keySounds.release();
            keySounds = null;
        }
        quietClick(getCurrentFocus());
    }

    /**
     * 按鍵音效開著時，桌面裡不響電視的系統音效，同一個按鍵才不會響兩次。系統音效在兩個地方響：
     * 按 OK 時元件的 performClick（看元件自己的 isSoundEffectsEnabled，選到時關掉），
     * 和沒被元件處理的方向鍵由系統移動焦點時（ViewRootImpl.performFocusNavigation，見 moveFocusQuietly）。
     * 按鍵音效關著時照原本的樣子，跟著電視的設定。
     */
    private void quietClick(View v) {
        if (v != null) v.setSoundEffectsEnabled(keySounds == null);
    }

    private final Rect navRect = new Rect();

    /**
     * 按鍵音效開著時，沒被元件處理的方向鍵改由桌面自己移動焦點：系統移動焦點時會再響一次電視的導覽音效。
     * 找下一個焦點的方式照抄 Android 的 ViewRootImpl.performFocusNavigation，選到的位置和系統移動的一樣。
     * 回傳 false 時交給系統處理（找不到下一個焦點，系統也不會響）。
     */
    private boolean moveFocusQuietly(KeyEvent e) {
        if (keySounds == null || e.getAction() != KeyEvent.ACTION_DOWN || !e.hasNoModifiers()) return false;
        int dir;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT: dir = View.FOCUS_LEFT; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dir = View.FOCUS_RIGHT; break;
            case KeyEvent.KEYCODE_DPAD_UP: dir = View.FOCUS_UP; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dir = View.FOCUS_DOWN; break;
            default: return false;
        }
        View root = getWindow().getDecorView();
        View focused = root.findFocus();
        if (focused == null) return false;
        View next = focused.focusSearch(dir);
        if (next != null && next != focused) {
            focused.getFocusedRect(navRect);
            if (root instanceof ViewGroup) {
                ((ViewGroup) root).offsetDescendantRectToMyCoords(focused, navRect);
                ((ViewGroup) root).offsetRectIntoDescendantCoords(next, navRect);
            }
            if (next.requestFocus(dir, navRect)) return true;
        }
        return root.dispatchUnhandledMove(focused, dir);
    }

    private String keySoundsSummary() {
        return prefs.getBoolean(KeySounds.K_ON, false)
                ? KeySounds.STYLE_NAMES[prefs.getInt(KeySounds.K_STYLE, 0)] : "關";
    }

    private Overlay.Page keySoundsPage() {
        final boolean on = prefs.getBoolean(KeySounds.K_ON, false);
        Overlay.Page p = new Overlay.Page("按鍵音效")
                .toggle(R.drawable.ic_volume, "啟用按鍵音效", on, () -> {
                    setPref(KeySounds.K_ON, !on);
                    updateKeySounds();
                    overlay.refresh();
                })
                .sub("只在這個桌面裡響；打開後，桌面裡不會再響電視的系統音效");
        if (!on) return p;
        p.section("音色");
        int style = prefs.getInt(KeySounds.K_STYLE, 0);
        for (int i = 0; i < KeySounds.STYLE_NAMES.length; i++) {
            final int v = i;
            p.radio(KeySounds.STYLE_NAMES[i], style == i, () -> {
                setPref(KeySounds.K_STYLE, v);
                updateKeySounds();
                keySounds.preview();
                overlay.refresh();
            });
            if (i == KeySounds.STYLE_SYSTEM) p.sub("和電視系統選單一樣的導覽音效");
        }
        p.section("音量");
        int vol = prefs.getInt(KeySounds.K_VOL, KeySounds.VOL_DEF);
        for (int i = 0; i < KeySounds.VOL_NAMES.length; i++) {
            final int v = i;
            p.radio(KeySounds.VOL_NAMES[i], vol == i, () -> {
                setPref(KeySounds.K_VOL, v);
                updateKeySounds();
                keySounds.preview();
                overlay.refresh();
            });
        }
        return p;
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        armSaver();   // 有按鍵就重新計算閒置時間
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // 遙控器的選單鍵 = 長按，打開 App 選單
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            View f = getCurrentFocus();
            if (f != null && f.isLongClickable()) {
                f.performLongClick();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_EPG) return;
        refreshMedia();
        if (overlay.isShowing()) overlay.refresh();   // 從待完成的設定要的權限
        else if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) focusDefault();
    }

    // ---------- 共用小工具 ----------

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    /** App 卡片的圓角是卡片高度的幾倍 */
    private static final float CARD_RADIUS = 0.26f;

    /**
     * 同心圓角：外框的圓角 = 裡面元件的圓角 + 元件到外框的距離，
     * 兩層的弧線才會平行（Apple 的 concentric 規則）。
     */
    private static float concentric(float innerRadius, int inset) {
        return innerRadius + inset;
    }

    private GradientDrawable round(int fill, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        return g;
    }

    private GradientDrawable oval(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        return g;
    }

    /** 聚焦外框（焦點色）；外觀設定選「不顯示」時沒有 */
    private GradientDrawable ring(float radius) {
        if (outline == 2) return null;
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.TRANSPARENT);
        g.setCornerRadius(radius);
        g.setStroke(dp(outline == 1 ? 5 : 3), focusC);
        return g;
    }

    /**
     * 聚焦時浮起來：elevation 讓它蓋在旁邊的卡片上。打開「導覽光暈」時，
     * 把陰影換成焦點色、只留環繞四周的那一層（Android 9 以上才能改陰影顏色），在深色背景上看起來像光暈
     */
    private void lift(View v, boolean has) {
        v.setElevation(has ? dp(glowOn ? 18 : 12) : 0);
        if (Build.VERSION.SDK_INT >= 28) {
            v.setOutlineAmbientShadowColor(has && glowOn ? focusC : 0x0A000000);
            v.setOutlineSpotShadowColor(has && glowOn ? Color.TRANSPARENT : Color.BLACK);
        }
    }

    /** 文字、符號放在底色 on 上的顏色：自訂了就用自訂的，否則依底色深淺用白字或深色字 */
    private int fg(int on) {
        if (textC != null) return textC;
        return isLight(on) ? DARK_TEXT : Color.WHITE;
    }

    private int fg(int on, int alpha) {
        return (fg(on) & 0xFFFFFF) | (alpha << 24);
    }

    private int sym(int on) {
        return symC != null ? symC : fg(on);
    }

    private static boolean isLight(int c) {
        return Color.luminance(c) > 0.3f;
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        if (isLight(color)) t.setShadowLayer(dp(4), 0, dp(1), 0x66000000);   // 深色字不加陰影
        return t;
    }

    private TextClock clock(String format, float sp, int color, boolean bold) {
        TextClock c = new TextClock(this);
        c.setFormat24Hour(format);
        c.setFormat12Hour(format);
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        c.setTextColor(color);
        c.setIncludeFontPadding(false);
        c.setGravity(Gravity.CENTER);
        if (bold) c.setTypeface(Typeface.DEFAULT_BOLD);
        if (isLight(color)) c.setShadowLayer(dp(4), 0, dp(1), 0x66000000);
        return c;
    }

    private LinearLayout box(int orientation) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(orientation);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    /** 聚焦時放大、加外框與陰影（照外觀設定：放不放大、外框粗細、光暈）。 */
    private void setupFocus(View v, final float radius, final float scale) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View view, boolean has) {
                float s = has && zoomOn ? scale : 1f;
                view.animate().scaleX(s).scaleY(s).setDuration(120).start();
                view.setForeground(has ? ring(radius) : null);
                lift(view, has);
            }
        });
    }

    /** 媒體卡（繼續觀看、推薦）聚焦時的放大倍率 */
    private float mediaScale() {
        int i = prefs.getInt(K_UI_MEDIA_ZOOM, MEDIA_ZOOM_DEFAULT);
        return 1f + MEDIA_ZOOM[Math.max(0, Math.min(MEDIA_ZOOM.length - 1, i))] / 100f;
    }

    /** 圓形按鈕（狀態列的 Wi-Fi、齒輪）。聚焦時變成焦點色的底（預設白色）。 */
    private ImageView circleButton(int icon, int size, final Runnable action) {
        final ImageView b = new ImageView(this);
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = Math.round(size * 0.24f);
        b.setPadding(p, p, p, p);
        b.setImageTintList(ColorStateList.valueOf(sym(raised)));
        b.setBackground(oval(raised));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                v.setBackground(oval(has ? focusC : raised));
                ((ImageView) v).setImageTintList(ColorStateList.valueOf(
                        has ? (isLight(focusC) ? DARK_ICON : Color.WHITE) : sym(raised)));
                float s = has && zoomOn ? 1.1f : 1f;
                v.animate().scaleX(s).scaleY(s).setDuration(120).start();
                lift(v, has && glowOn);
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { action.run(); }
        });
        return b;
    }

    /** 可左右捲動的一列；焦點移動時兩側多留 margin，放大的卡片才不會貼邊被切。 */
    private HorizontalScrollView hScroll(final int margin) {
        HorizontalScrollView h = new HorizontalScrollView(this) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                Rect r = new Rect(rect);
                r.left -= margin;
                r.right += margin;
                return super.computeScrollDeltaToGetChildRectOnScreen(r);
            }
        };
        h.setHorizontalScrollBarEnabled(false);
        h.setOverScrollMode(View.OVER_SCROLL_NEVER);
        h.setClipToPadding(false);
        return h;
    }

    /** 開 App 的轉場（外觀設定）：系統預設、從選到的卡片放大、淡入 */
    private Bundle launchOpts() {
        int m = prefs.getInt(K_UI_LAUNCH, 0);
        View src = getCurrentFocus();
        if (m == 1 && src != null) {
            return ActivityOptions.makeScaleUpAnimation(src, 0, 0, src.getWidth(), src.getHeight()).toBundle();
        }
        if (m == 2) {
            return ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
                    .toBundle();
        }
        return null;
    }

    private void launch(Intent intent) {
        try {
            startActivity(intent, launchOpts());
            if (intent.getComponent() != null) markUsed(intent.getComponent().getPackageName());
        } catch (Exception e) {
            Toast.makeText(this, "無法開啟這個 App", Toast.LENGTH_SHORT).show();
        }
    }

    /** 最近使用：只記從這個桌面開的 App（「pkg=時間;…」，最多 60 個） */
    private Map<String, Long> lastUsed() {
        Map<String, Long> m = new HashMap<>();
        for (String it : prefs.getString(K_LAST_USED, "").split(";")) {
            int eq = it.indexOf('=');
            if (eq <= 0) continue;
            try {
                m.put(it.substring(0, eq), Long.parseLong(it.substring(eq + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
        return m;
    }

    private void markUsed(String pkg) {
        final Map<String, Long> m = lastUsed();
        m.put(pkg, System.currentTimeMillis());
        List<String> keys = new ArrayList<>(m.keySet());
        Collections.sort(keys, (a, b) -> Long.compare(m.get(b), m.get(a)));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keys.size() && i < 60; i++) {
            if (sb.length() > 0) sb.append(';');
            sb.append(keys.get(i)).append('=').append(m.get(keys.get(i)));
        }
        prefs.edit().putString(K_LAST_USED, sb.toString()).apply();
        if (prefs.getInt(K_FAV_SORT, FAV_SORT_MANUAL) == 1) dockDirty = true;
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            launch(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    private void openAppInfo(String pkg) {
        launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private String focusedTag() {
        View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    private boolean restoreFocus(String tag) {
        if (tag == null) return false;
        View v = scroll.findViewWithTag(tag);
        return v != null && v.requestFocus();
    }

    private View findTagPrefix(View v, String prefix, String exclude) {
        Object t = v.getTag();
        if (t instanceof String && ((String) t).startsWith(prefix) && !t.equals(exclude)
                && v.isFocusable()) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findTagPrefix(g.getChildAt(i), prefix, exclude);
                if (r != null) return r;
            }
        }
        return null;
    }

    /** 預設焦點：繼續觀看第一張 → 常用第一個 → 第一個 App。 */
    private void focusDefault() {
        View t = defaultTarget();
        scroll.scrollTo(0, 0);
        if (t != null) t.requestFocus();
    }

    /** 首頁的第一個卡片：照列的順序找第一個能選的（權限提示卡和「＋」先跳過） */
    private View defaultTarget() {
        View t = null;
        for (String id : rowOrder()) {
            boolean app = isAppRow(id);
            t = findTagPrefix(slotOf(id), app ? "app:" : id + ":",
                    app || id.equals("in") ? null : id.equals("fav") ? "fav:+" : id + ":perm");
            if (t != null) break;
        }
        if (t == null) t = findTagPrefix(dockSlot, "fav:", null);
        return t;
    }

    /** 首頁已經在最上面、選的是第一個卡片（按返回鍵沒有地方可以回去） */
    private boolean homeAtStart() {
        View t = defaultTarget();
        return scroll.getScrollY() == 0 && (t == null || getCurrentFocus() == t);
    }

    /**
     * 往下捲時選到的卡片固定停的高度（離畫面頂端）：和捲到最上面時第一個卡片一樣高，
     * 至少留出區塊標題的空間
     */
    private int focusLine() {
        int line = dp(102);
        View t = defaultTarget();
        if (t != null && t.isLaidOut() && pageBox != null) {
            Rect r = new Rect();
            t.getDrawingRect(r);
            pageBox.offsetDescendantRectToMyCoords(t, r);
            line = r.top;
        }
        return Math.min(Math.max(line, dp(72)), dp(140));   // 第一個卡片被推到底部（常用列固定在底部）時不要跟著它
    }

    // ---------- 版面骨架 ----------

    private void computeSizes() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = Math.max(dm.widthPixels, dm.heightPixels);
        sidePad = dp(56);
        gap = dp(20);
        dockPad = dp(14);
        int avail = screenW - 2 * sidePad;
        contentW = avail;
        cardW = (avail - gap * (APPS_PER_ROW - 1)) / APPS_PER_ROW;
        cardH = Math.round(cardW * 9f / 16f);
        // 常用列和小工具列的外框對齊頁面左右邊界，裡面的卡片再往內縮 dockPad，所以比分類列的卡片小一點
        dockW = (avail - 2 * dockPad - gap * (APPS_PER_ROW - 1)) / APPS_PER_ROW;
        dockH = Math.round(dockW * 9f / 16f);
    }

    private void buildUi() {
        // 背景是純黑：直接用主題的 windowBackground，不另外畫桌布
        FrameLayout root = new FrameLayout(this);

        final int topMargin = dp(64), bottomMargin = dp(40);
        scroll = new ScrollView(this) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                int h = getHeight();
                if (h <= 0) {
                    Rect r = new Rect(rect);
                    r.top -= topMargin;
                    r.bottom += bottomMargin;
                    return super.computeScrollDeltaToGetChildRectOnScreen(r);
                }
                // 第一個畫面放得下的（包括固定在底部的常用列）：捲回最上面，第一個畫面維持原樣
                if (rect.bottom + dp(16) <= h) return -getScrollY();
                // 其他的：選到的卡片固定停在和第一個區塊一樣的高度，內容往上捲（超出範圍時 ScrollView 會自己夾住）
                return rect.top - focusLine() - getScrollY();
            }

            @Override
            protected float getBottomFadingEdgeStrength() {
                return 0f;   // 只淡出上緣（上一個區塊被切到的地方），下緣固定在底部的常用列不要被淡掉
            }
        };
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(40));
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);

        // 整頁內容；clipToPadding=false 修正聚焦卡片在左右邊被切掉
        // 常用列「固定在畫面底部」：量完一次後，算出把常用列（連同上面幾列）推到第一個畫面
        // 最下面要多少空間，加在那一組最上面一列的上邊距；下一列再往下推到畫面外，
        // 不露出半截列名。改完再量一次
        pageBox = new LinearLayout(this) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                if (pinView != null) {
                    ((MarginLayoutParams) pinView.getLayoutParams()).topMargin = 0;
                    pinView = null;
                }
                if (pinNext != null) {
                    ((MarginLayoutParams) pinNext.getLayoutParams()).topMargin = 0;
                    pinNext = null;
                }
                super.onMeasure(widthSpec, heightSpec);
                View start = pinGroupStart();
                if (start == null) return;
                int bottom = getPaddingTop();
                View next = null;
                boolean past = false;
                for (int i = 0; i < getChildCount(); i++) {
                    View c = getChildAt(i);
                    if (c.getVisibility() == GONE) continue;
                    if (past) {
                        if (c.getMeasuredHeight() > 0) { next = c; break; }
                        continue;
                    }
                    MarginLayoutParams lp = (MarginLayoutParams) c.getLayoutParams();
                    bottom += lp.topMargin + c.getMeasuredHeight() + lp.bottomMargin;
                    if (c == dockSlot) past = true;
                }
                int viewport = scroll.getHeight() > 0 ? scroll.getHeight()
                        : getResources().getDisplayMetrics().heightPixels;
                int extra = viewport - dp(32) - bottom;
                if (extra <= 0) return;
                ((MarginLayoutParams) start.getLayoutParams()).topMargin = extra;
                pinView = start;
                if (next != null) {
                    ((MarginLayoutParams) next.getLayoutParams()).topMargin = dp(32);
                    pinNext = next;
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        pageBox.setOrientation(LinearLayout.VERTICAL);
        pageBox.setClipChildren(false);
        pageBox.setClipToPadding(false);
        pageBox.setPadding(sidePad, dp(24), sidePad, dp(56));
        headerSlot = box(LinearLayout.VERTICAL);
        continueSlot = box(LinearLayout.VERTICAL);
        recommendSlot = box(LinearLayout.VERTICAL);
        dockSlot = box(LinearLayout.VERTICAL);
        liveSlot = box(LinearLayout.VERTICAL);
        inputsSlot = box(LinearLayout.VERTICAL);
        pageBox.addView(headerSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        layoutRows();
        scroll.addView(pageBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        overlay = new Overlay(this, root, scroll, this::restoreFocus);
    }

    // ---------- 首頁上方：狀態列 ----------

    private void renderHeader() {
        headerSlot.removeAllViews();
        sbPill = null;
        pillNet = null;
        pillBt = null;
        sbHideViews.clear();
        sbTicks.clear();
        if (sbShow()) headerSlot.addView(buildStatusBar());
        updateNet();
        updateBt();
        sbTick.run();
    }

    private boolean sbShow() {
        return prefs.getBoolean(K_SB_SHOW, true);
    }

    private boolean sbContent(String id) {
        for (String[] c : SB_CONTENT) {
            if (c[0].equals(id)) return prefs.getBoolean("sb_c_" + id, "1".equals(c[2]));
        }
        return false;
    }

    private boolean sbFocusOnly(String id) {
        return prefs.getBoolean("sb_f_" + id, false);
    }

    private int sbTint() {
        return tintColor(K_SB_TINT, K_SB_TINT_COLOR);
    }

    /** 背景色調：中性（surface）、焦點色、深色、自訂顏色 */
    private int tintColor(String modeKey, String colorKey) {
        switch (prefs.getInt(modeKey, 0)) {
            case 1: return blend(surface, focusC, 0.22f);
            case 2: return 0xFF141414;
            case 3: return prefs.getInt(colorKey, TINT_PRESETS[2]);
            default: return surface;
        }
    }

    /** 背景形狀：膠囊（高度一半，和裡面的圓形按鈕同心）、大圓角、中圓角、小圓角 */
    private float sbRadius(int h) {
        switch (prefs.getInt(K_SB_SHAPE, 0)) {
            case 1: return dp(18);
            case 2: return dp(10);
            case 3: return dp(3);
            default: return h / 2f;
        }
    }

    private static int blend(int a, int b, float t) {
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    /** 狀態膠囊：時間（可加上午／下午）、日期、網路、藍牙、全部 App、齒輪。 */
    private View buildStatusBar() {
        LinearLayout bar = box(LinearLayout.HORIZONTAL);
        int align = prefs.getInt(K_SB_ALIGN, 2);
        bar.setGravity(Gravity.CENTER_VERTICAL
                | (align == 0 ? Gravity.START : align == 1 ? Gravity.CENTER_HORIZONTAL : Gravity.END));
        bar.setPadding(0, 0, 0, dp(14));

        final int size = dp(40), pad = dp(6), h = size + 2 * pad;
        LinearLayout pill = box(LinearLayout.HORIZONTAL);
        sbPill = pill;
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setMinimumHeight(h);
        pill.setPadding(dp(20), pad, pad, pad);
        boolean sbBg = prefs.getBoolean(K_SB_BG, true);
        if (sbBg) pill.setBackground(round(sbTint(), sbRadius(h)));
        int on = sbBg ? sbTint() : bg;   // 文字放在膠囊上，沒有背景時直接放在首頁背景上

        boolean h24 = prefs.getBoolean(K_SB_24H, true);
        LinearLayout timeBox = box(LinearLayout.HORIZONTAL);
        timeBox.setGravity(Gravity.CENTER_VERTICAL);
        timeBox.setTag("bar:text");
        if (!h24 && sbContent("ampm")) {
            TextView a = zhClock("a", 15, fg(on, 0xDD));
            a.setPadding(0, 0, dp(6), 0);
            timeBox.addView(a);
        }
        TextClock time = clock(h24 ? "HH:mm" : "h:mm", 24, fg(on), false);
        time.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        timeBox.addView(time);
        pill.addView(timeBox);
        if (sbFocusOnly("time")) sbHideViews.add(timeBox);

        if (sbContent("date")) {
            TextView d = zhClock("M月d日 EEE", 16, fg(on, 0xDD));
            d.setTag("bar:text");
            pill.addView(d);
            if (sbFocusOnly("date")) sbHideViews.add(d);
        }
        if (sbContent("net")) {
            pillNet = circleButton(R.drawable.ic_wifi, size, () -> openSettings(Settings.ACTION_WIFI_SETTINGS));
            pillNet.setTag("bar:net");
            pillNet.setContentDescription("網路");
            pill.addView(pillNet, new LinearLayout.LayoutParams(size, size));
            if (sbFocusOnly("net")) sbHideViews.add(pillNet);
        }
        if (sbContent("bt")) {
            pillBt = circleButton(R.drawable.ic_bluetooth, size,
                    () -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS));
            pillBt.setTag("bar:bt");
            pillBt.setContentDescription("藍牙");
            pill.addView(pillBt, new LinearLayout.LayoutParams(size, size));
            if (sbFocusOnly("bt")) sbHideViews.add(pillBt);
        }
        if (sbContent("allapps")) {
            ImageView all = circleButton(R.drawable.ic_apps, size, this::showAllApps);
            all.setTag("bar:allapps");
            all.setContentDescription("全部 App");
            pill.addView(all, new LinearLayout.LayoutParams(size, size));
            if (sbFocusOnly("allapps")) sbHideViews.add(all);
        }
        ImageView gear = circleButton(R.drawable.ic_settings, size, this::showSettings);
        gear.setTag("bar:gear");
        gear.setContentDescription("設定");
        pill.addView(gear, new LinearLayout.LayoutParams(size, size));
        if (sbFocusOnly("gear")) sbHideViews.add(gear);

        bar.addView(pill);
        sbFocused = false;
        applySbFocus();
        return bar;
    }

    /** 日期、上午／下午固定用台灣中文（TextClock 會跟著系統語言，英文系統會出現 Tue、PM） */
    private TextView zhClock(String pattern, float sp, int color) {
        TextView t = text(sp, color, false);
        sbTicks.add(new Object[]{t, new SimpleDateFormat(pattern, Locale.TAIWAN)});
        return t;
    }

    /** 焦點進出狀態列：顯示或收起「只在選到時出現」的元件 */
    private void onSbFocusChanged(View now) {
        boolean in = false;
        if (sbPill != null && now != null) {
            for (View v = now; v != null; ) {
                if (v == sbPill) {
                    in = true;
                    break;
                }
                ViewParent pv = v.getParent();
                v = pv instanceof View ? (View) pv : null;
            }
        }
        if (in == sbFocused) return;
        sbFocused = in;
        if (in && now == sbPill) {
            // 膠囊本身被選到（按鈕都收起來了）：先把按鈕叫出來，焦點交給第一顆
            for (View v : sbHideViews) v.setVisibility(View.VISIBLE);
            for (int i = 0; i < sbPill.getChildCount(); i++) {
                View c = sbPill.getChildAt(i);
                if (c.isFocusable() && c.getVisibility() == View.VISIBLE) {
                    c.requestFocus();
                    break;
                }
            }
        }
        applySbFocus();
    }

    private void applySbFocus() {
        if (sbPill == null) return;
        boolean f = sbFocused;
        for (View v : sbHideViews) v.setVisibility(f ? View.VISIBLE : View.GONE);
        sbPill.setAlpha(!f && prefs.getBoolean(K_SB_FOCUS_ALL, false) ? 0f : 1f);
        // 文字和按鈕之間的間距：只算看得到的元件
        boolean text = false, anyButton = false;
        View prev = null;
        for (int i = 0; i < sbPill.getChildCount(); i++) {
            View c = sbPill.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;
            boolean isText = "bar:text".equals(c.getTag());
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
            if (lp != null) {
                lp.leftMargin = prev == null ? 0 : isText ? dp(14) : text && !anyButton ? dp(16) : dp(8);
                c.setLayoutParams(lp);
            }
            if (isText) text = true;
            else anyButton = true;
            prev = c;
        }
        int pad = dp(6);
        sbPill.setPadding(text ? dp(20) : pad, pad, pad, pad);
        // 沒有看得到的按鈕時，讓膠囊本身可以被選到（選到後再把按鈕叫出來）
        sbPill.setFocusable(!anyButton);
    }

    // ---------- 設定面板（齒輪） ----------

    private void showSettings() {
        overlay.showPage(Overlay.of(this::settingsPage));
    }

    private Overlay.Page settingsPage() {
        Overlay.Page p = new Overlay.Page(null)
                .row(R.drawable.ic_settings, "電視系統設定", null, Overlay.T_EXTERNAL, () -> {
                    overlay.close(false);
                    openSettings(Settings.ACTION_SETTINGS);
                });
        // 全部做完就不顯示；每次打開面板都重新檢查，哪一項變回沒做完（例如換了預設桌面）會再出現
        int done = setupDone();
        if (done < SETUP_STEPS) {
            p.row(R.drawable.ic_checklist, "待完成的設定", "還有 " + (SETUP_STEPS - done) + " 項",
                    Overlay.T_MORE, () -> overlay.push(Overlay.of(this::setupPage)));
        }
        return p.section("首頁")
                .row(R.drawable.ic_vertical_align_top, "頂端狀態列", sbShow() ? "顯示" : "隱藏",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::statusBarPage)))
                .row(R.drawable.ic_view_agenda, "分類", null,
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::rowsPage)))
                .sub("要顯示哪些分類、順序、新增分類")
                .section("外觀")
                .row(R.drawable.ic_wallpaper, "背景顏色", bgName(), Overlay.T_MORE, this::pickBackground)
                .swatch(bg)
                .row(R.drawable.ic_invert_colors, "淺色／深色模式", UI_MODE_NAMES[prefs.getInt(K_UI_MODE, UI_MODE_DARK)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::uiModePage)))
                .row(R.drawable.ic_format_color_text, "文字與圖示顏色",
                        prefs.getInt(K_UI_TEXT, 0) == 0 && prefs.getInt(K_UI_SYM, 0) == 0 ? "自動" : "自訂",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::fgColorsPage)))
                .row(R.drawable.ic_focus, "選取效果", null,
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::effectsPage)))
                .sub("選取顏色、放大、光暈、外框")
                .row(R.drawable.ic_animation, "動畫", null,
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::motionPage)))
                .sub("開啟 App、面板滑動、背景顏色漸變")
                .toggle(R.drawable.ic_label, "顯示 App 名稱", labelsOn, () -> {
                    setPref(K_UI_LABELS, !labelsOn);
                    themeChanged();
                })
                .sub("App 卡片下面顯示名稱")
                .section("功能")
                .row(R.drawable.ic_power, "開機自動開 App", autostartName(), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::autostartPage)))
                .row(R.drawable.ic_bedtime, "螢幕保護程式", saverSummary(), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::saverPage)))
                .row(R.drawable.ic_timer, "定時與鬧鐘", timersSummary(), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::timersPage)))
                .row(R.drawable.ic_brightness, "夜燈與調暗", screenSummary(), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::screenPage)))
                .row(R.drawable.ic_volume, "按鍵音效", keySoundsSummary(), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::keySoundsPage)))
                .section("其他")
                .row(R.drawable.ic_build, "備份與工具", null, Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::toolsPage)))
                .sub("備份與還原、匯出設定、ADB 指令、重設")
                .row(R.drawable.ic_info, "版本", versionName(getPackageName()), Overlay.T_NONE, null);
    }

    /** 平常用不到的：備份、搬設定、ADB、重新啟動與重設，收在第一層的一列裡 */
    private Overlay.Page toolsPage() {
        return new Overlay.Page("備份與工具")
                .section("備份")
                .row(R.drawable.ic_backup, "備份與還原", backupSummary(), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::backupPage)))
                .row(R.drawable.ic_qr, "用手機匯出／匯入", null, Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::setupFilePage)))
                .sub("用手機下載或上傳設定檔，搬到另一台電視")
                .section("工具")
                .row(R.drawable.ic_adb, "ADB 指令", adbOn() ? "已開啟" : "未開啟", Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::adbPage)))
                .row(R.drawable.ic_refresh, "重新啟動桌面", null, Overlay.T_NONE, this::restartLauncher)
                .row(R.drawable.ic_reset_all, "重設所有桌面設定", null, Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::resetAllPage)));
    }

    // ---------- 待完成的設定 ----------

    private static final int SETUP_STEPS = 2;

    /** 已完成幾項：設為預設桌面、允許讀取電視節目資料 */
    private int setupDone() {
        return (isDefaultHome() ? 1 : 0) + (hasEpg() ? 1 : 0);
    }

    private boolean isDefaultHome() {
        ResolveInfo ri = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    private boolean hasEpg() {
        return checkSelfPermission(PERM_EPG) == PackageManager.PERMISSION_GRANTED;
    }

    private Overlay.Page setupPage() {
        int done = setupDone();
        Overlay.Page p = new Overlay.Page("待完成的設定")
                .section(done == SETUP_STEPS ? "全部完成" : "還有 " + (SETUP_STEPS - done) + " 項沒完成");
        boolean home = isDefaultHome();
        p.row(R.drawable.ic_home, "設為預設桌面", home ? "已完成" : "去設定", Overlay.T_EXTERNAL, this::openHomeSettings)
                .sub(home ? "按 HOME 鍵會回到這個桌面" : "按 HOME 鍵才會回到這個桌面");
        boolean epg = hasEpg();
        p.row(R.drawable.ic_live_tv, "讀取電視節目資料", epg ? "已完成" : "允許", epg ? Overlay.T_NONE : Overlay.T_MORE,
                epg ? null : this::askEpgPermission)
                .sub("繼續觀看、推薦、直播電視要用");
        return p;
    }

    /** 選預設桌面的系統畫面；電視沒有這個畫面時說明怎麼做 */
    private void openHomeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            overlay.close(false);
        } catch (Exception e) {
            Toast.makeText(this, isDefaultHome() ? "已經是預設桌面"
                    : "這台電視沒有選預設桌面的畫面：要用電腦以 ADB 停用原廠桌面（見說明文件）", Toast.LENGTH_LONG).show();
        }
    }

    // ---------- 開機自動開啟 App ----------

    /**
     * 開機後第一次回到桌面時，開「上次開的 App」或指定的 App。
     * 用系統的開機次數判斷是不是剛開機（每次開機只開一次），並且只在開機 10 分鐘內做，
     * 之後桌面被系統重開也不會再跳。由桌面自己（在前景）開，不用開機廣播。
     */
    private boolean autostart() {
        int mode = prefs.getInt(K_AUTO_MODE, 0);
        int boot;
        try {
            boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT);
        } catch (Exception e) {
            return false;
        }
        if (prefs.getInt(K_AUTO_BOOT, -1) == boot) return false;
        prefs.edit().putInt(K_AUTO_BOOT, boot).apply();
        if (mode == 0 || SystemClock.elapsedRealtime() > 10 * 60_000L) return false;
        String pkg = mode == 1 ? lastOpened() : prefs.getString(K_AUTO_PKG, null);
        AppEntry e = pkg == null ? null : appMap.get(pkg);
        if (e == null) return false;
        launch(e.launch);
        return true;
    }

    /** 最近一次從這個桌面開的 App */
    private String lastOpened() {
        String best = null;
        long t = 0;
        for (Map.Entry<String, Long> it : lastUsed().entrySet()) {
            if (it.getValue() > t) {
                t = it.getValue();
                best = it.getKey();
            }
        }
        return best;
    }

    private String autostartName() {
        switch (prefs.getInt(K_AUTO_MODE, 0)) {
            case 1: return "上次開的 App";
            case 2:
                AppEntry e = appMap.get(prefs.getString(K_AUTO_PKG, ""));
                return e != null ? e.label : "不自動開啟";
            default: return "不自動開啟";
        }
    }

    private Overlay.Page autostartPage() {
        int mode = prefs.getInt(K_AUTO_MODE, 0);
        String pkg = prefs.getString(K_AUTO_PKG, "");
        if (mode == 2 && !appMap.containsKey(pkg)) mode = 0;   // 指定的 App 已解除安裝
        Overlay.Page p = new Overlay.Page("開機自動開 App")
                .radio("不自動開啟", mode == 0, () -> setAutostart(0, null))
                .radio("上次開的 App", mode == 1, () -> setAutostart(1, null))
                .sub("最近一次從這個桌面開的 App")
                .section("指定 App");
        List<AppEntry> list = new ArrayList<>(apps);
        final Collator c = Collator.getInstance(Locale.TAIWAN);
        Collections.sort(list, (a, b) -> c.compare(a.label, b.label));
        for (final AppEntry e : list) {
            p.radio(e.label, mode == 2 && e.pkg.equals(pkg), () -> setAutostart(2, e.pkg));
        }
        return p;
    }

    private void setAutostart(int mode, String pkg) {
        SharedPreferences.Editor ed = prefs.edit().putInt(K_AUTO_MODE, mode);
        if (pkg != null) ed.putString(K_AUTO_PKG, pkg);
        ed.apply();
        overlay.back();
    }

    // ---------- 螢幕保護程式 ----------

    /** 重新計算閒置時間：在桌面閒置設定的時間後顯示螢幕保護 */
    private void armSaver() {
        handler.removeCallbacks(idleRun);
        if (resumed && saver == null && prefs.getBoolean(Saver.K_ON, false)) {
            handler.postDelayed(idleRun, Saver.afterMs(prefs));
        }
    }

    private void showSaver() {
        handler.removeCallbacks(idleRun);
        if (saver != null || !resumed) return;
        saver = new Saver(this, prefs);
        ((FrameLayout) findViewById(android.R.id.content)).addView(saver, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void hideSaver() {
        if (saver != null) {
            ViewGroup parent = (ViewGroup) saver.getParent();
            if (parent != null) parent.removeView(saver);
            saver = null;
        }
        armSaver();
    }

    private String saverSummary() {
        if (!prefs.getBoolean(Saver.K_ON, false)) return "關";
        int i = prefs.getInt(Saver.K_AFTER, Saver.AFTER_DEF);
        return Saver.AFTER_NAMES[i >= 0 && i < Saver.AFTER_NAMES.length ? i : Saver.AFTER_DEF] + "後";
    }

    private Overlay.Page saverPage() {
        final boolean on = prefs.getBoolean(Saver.K_ON, false), clock = prefs.getBoolean(Saver.K_CLOCK, true);
        int style = prefs.getInt(Saver.K_STYLE, Saver.STYLE_CLOCK);
        Overlay.Page p = new Overlay.Page("螢幕保護程式")
                .toggle(R.drawable.ic_bedtime, "啟用螢幕保護程式", on, () -> {
                    setPref(Saver.K_ON, !on);
                    armSaver();
                    overlay.refresh();
                })
                .sub("在這個桌面閒置一段時間後開始")
                .row(R.drawable.ic_schedule, "閒置多久後開始", Saver.AFTER_NAMES[prefs.getInt(Saver.K_AFTER, Saver.AFTER_DEF)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("閒置多久後開始",
                                Saver.AFTER_NAMES, Saver.K_AFTER, Saver.AFTER_DEF, this::armSaver))))
                .row(R.drawable.ic_play_circle, "立即測試", null, Overlay.T_NONE, () -> {
                    overlay.close(false);
                    handler.post(this::showSaver);
                })
                .row(R.drawable.ic_input, "設為電視的螢幕保護程式", systemSaverSet() ? "已設定" : "未設定",
                        Overlay.T_EXTERNAL, this::openDreamSettings)
                .sub("電視閒置時，在其他 App 上也會出現")
                .section("內容")
                .row(R.drawable.ic_style, "樣式", Saver.STYLE_NAMES[style], Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(() -> choicePage("樣式", Saver.STYLE_NAMES,
                                Saver.K_STYLE, Saver.STYLE_CLOCK, () -> { }))));
        if (style == Saver.STYLE_POSTERS) {
            p.sub("繼續觀看與推薦的節目海報，沒有海報時顯示時鐘")
                    .toggle(R.drawable.ic_schedule, "顯示時鐘", clock, () -> {
                        setPref(Saver.K_CLOCK, !clock);
                        overlay.refresh();
                    })
                    .sub("海報右下角顯示時間與日期");
        } else if (style == Saver.STYLE_CLOCK) {
            p.sub("每分鐘換個位置，避免烙印");
        }
        p.row(R.drawable.ic_brightness, "亮度", Saver.DIM_NAMES[prefs.getInt(Saver.K_DIM, 0)], Overlay.T_MORE,
                () -> overlay.push(Overlay.of(() -> choicePage("亮度", Saver.DIM_NAMES, Saver.K_DIM, 0, () -> { }))));
        return p;
    }

    /** 系統螢幕保護程式是不是這個桌面的 */
    private boolean systemSaverSet() {
        try {
            String c = Settings.Secure.getString(getContentResolver(), "screensaver_components");
            return c != null && c.contains(getPackageName() + "/");
        } catch (Exception e) {
            return false;
        }
    }

    /** 選螢幕保護程式的系統畫面；Google TV 沒有這個畫面時說明怎麼做 */
    private void openDreamSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_DREAM_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            overlay.close(false);
        } catch (Exception e) {
            Toast.makeText(this, systemSaverSet() ? "已經設定好了"
                    : "這台電視沒有選螢幕保護程式的畫面：要用電腦以 ADB 設定（見說明文件）", Toast.LENGTH_LONG).show();
        }
    }

    // ---------- 定時與鬧鐘、夜燈與調暗 ----------

    private String timersSummary() {
        long stop = Timers.stopAt(this);
        if (stop > 0) return Timers.minutesLeft(stop) + " 分鐘後暫停";
        if (prefs.getBoolean(Timers.K_ALARM_ON, false)) return "鬧鐘 " + Timers.alarmTime(prefs);
        return null;
    }

    private Overlay.Page timersPage() {
        long stop = Timers.stopAt(this);
        return new Overlay.Page("定時與鬧鐘")
                .row(R.drawable.ic_timer, "定時暫停播放", stop > 0 ? "還有 " + Timers.minutesLeft(stop) + " 分鐘" : "關",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::stopTimerPage)))
                .sub("時間到會暫停播放並回到桌面")
                .row(R.drawable.ic_alarm, "鬧鐘", prefs.getBoolean(Timers.K_ALARM_ON, false)
                                ? Timers.alarmTime(prefs) : "關",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::alarmPage)));
    }

    private String screenSummary() {
        int dim = prefs.getInt(Timers.K_DIM, 0);
        List<String> on = new ArrayList<>();
        if (prefs.getInt(Timers.K_NIGHT, 0) != 0) on.add("夜燈");
        if (dim != 0) on.add("調暗 " + Timers.DIM_PCT[dim] + "%");
        return on.isEmpty() ? null : String.join("、", on);
    }

    private Overlay.Page screenPage() {
        int dim = prefs.getInt(Timers.K_DIM, 0);
        return new Overlay.Page("夜燈與調暗")
                .row(R.drawable.ic_nightlight, "夜燈", nightSummary(), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::nightPage)))
                .sub("畫面偏暖色，晚上比較不刺眼")
                .row(R.drawable.ic_brightness, "額外調暗", dim == 0 ? "不調暗" : Timers.DIM_PCT[dim] + "%",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::dimPage)))
                .sub("在電視最暗的亮度上再調暗");
    }

    private Overlay.Page stopTimerPage() {
        long stop = Timers.stopAt(this);
        Overlay.Page p = new Overlay.Page("定時暫停播放");
        if (stop > 0) {
            p.row(R.drawable.ic_close, "取消定時", "還有 " + Timers.minutesLeft(stop) + " 分鐘", Overlay.T_NONE, () -> {
                Timers.cancelStop(this);
                overlay.back();
            });
        }
        p.section("從現在開始");
        for (final int m : Timers.STOP_MIN) {
            p.row(R.drawable.ic_timer, m + " 分鐘", null, Overlay.T_NONE, () -> {
                Timers.startStop(this, m);
                overlay.back();
            });
        }
        return p;
    }

    private static String[] numberNames(int from, int to, int step) {
        List<String> out = new ArrayList<>();
        for (int i = from; i <= to; i += step) out.add(String.format(Locale.US, "%02d", i));
        return out.toArray(new String[0]);
    }

    private Overlay.Page alarmPage() {
        final boolean on = prefs.getBoolean(Timers.K_ALARM_ON, false);
        int h = prefs.getInt(Timers.K_ALARM_H, Timers.ALARM_H_DEF), m = prefs.getInt(Timers.K_ALARM_M, 0);
        Runnable changed = () -> Timers.scheduleAlarm(this);
        return new Overlay.Page("鬧鐘")
                .toggle(R.drawable.ic_alarm, "鬧鐘", on, () -> {
                    setPref(Timers.K_ALARM_ON, !on);
                    Timers.scheduleAlarm(this);
                    overlay.refresh();
                })
                .sub("時間到會響鈴，並在畫面上顯示時間")
                .section("時間")
                .row(R.drawable.ic_schedule, "小時", String.format(Locale.US, "%02d", h), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(() -> choicePage("小時", numberNames(0, 23, 1),
                                Timers.K_ALARM_H, Timers.ALARM_H_DEF, changed))))
                .row(R.drawable.ic_schedule, "分鐘", String.format(Locale.US, "%02d", m), Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(() -> choicePage("分鐘", numberNames(0, 55, 5),
                                prefs.getInt(Timers.K_ALARM_M, 0) / 5, v -> {
                                    setPref(Timers.K_ALARM_M, v * 5);
                                    changed.run();
                                }))))
                .row(R.drawable.ic_repeat, "重複", Timers.REPEAT_NAMES[prefs.getInt(Timers.K_ALARM_REPEAT, 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("重複",
                                Timers.REPEAT_NAMES, Timers.K_ALARM_REPEAT, 0, changed))))
                .row(R.drawable.ic_play_circle, "試響", null, Overlay.T_NONE, () -> {
                    overlay.close(false);
                    Timers.showAlarm(this);
                })
                .sub("現在響一次");
    }

    private String nightSummary() {
        int mode = prefs.getInt(Timers.K_NIGHT, 0);
        if (mode != 2) return Timers.NIGHT_NAMES[mode];
        return String.format(Locale.US, "%02d:00–%02d:00", prefs.getInt(Timers.K_NIGHT_FROM, Timers.NIGHT_FROM_DEF),
                prefs.getInt(Timers.K_NIGHT_TO, Timers.NIGHT_TO_DEF));
    }

    /** 夜燈、額外調暗要蓋在所有畫面上：沒有權限時在頁首放一列去開 */
    private void overlayPermissionRow(Overlay.Page p, String why) {
        if (Settings.canDrawOverlays(this)) return;
        p.row(R.drawable.ic_layers, "允許顯示在其他 App 上層", "去設定", Overlay.T_EXTERNAL, this::askOverlayPermission)
                .sub(why + "，按下後在系統畫面打開");
    }

    private void askOverlayPermission() {
        refreshOnResume = true;
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            refreshOnResume = false;
            Toast.makeText(this, "這台電視沒有這個權限的設定畫面", Toast.LENGTH_LONG).show();
        }
    }

    /** 選好夜燈或亮度：套用；還沒有權限就去要 */
    private void filterChanged() {
        Timers.applyFilter(this);
        if (!Settings.canDrawOverlays(this) && (prefs.getInt(Timers.K_NIGHT, 0) != 0
                || prefs.getInt(Timers.K_DIM, 0) != 0)) {
            askOverlayPermission();
        }
        overlay.refresh();
    }

    private Overlay.Page nightPage() {
        int mode = prefs.getInt(Timers.K_NIGHT, 0);
        Overlay.Page p = new Overlay.Page("夜燈");
        overlayPermissionRow(p, "夜燈要蓋在所有畫面上");
        for (int i = 0; i < Timers.NIGHT_NAMES.length; i++) {
            final int v = i;
            p.radio(Timers.NIGHT_NAMES[i], mode == i, () -> {
                setPref(Timers.K_NIGHT, v);
                filterChanged();
            });
        }
        Runnable changed = () -> Timers.applyFilter(this);
        if (mode == 2) {
            String[] hours = new String[24];
            for (int i = 0; i < 24; i++) hours[i] = String.format(Locale.US, "%02d:00", i);
            p.section("時段")
                    .row(R.drawable.ic_schedule, "開始", hours[prefs.getInt(Timers.K_NIGHT_FROM, Timers.NIGHT_FROM_DEF)],
                            Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("開始", hours,
                                    Timers.K_NIGHT_FROM, Timers.NIGHT_FROM_DEF, changed))))
                    .row(R.drawable.ic_schedule, "結束", hours[prefs.getInt(Timers.K_NIGHT_TO, Timers.NIGHT_TO_DEF)],
                            Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("結束", hours,
                                    Timers.K_NIGHT_TO, Timers.NIGHT_TO_DEF, changed))));
        }
        p.section("效果")
                .row(R.drawable.ic_nightlight, "強度",
                        Timers.LEVEL_NAMES[prefs.getInt(Timers.K_NIGHT_LEVEL, Timers.LEVEL_DEF)], Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(() -> choicePage("強度", Timers.LEVEL_NAMES,
                                Timers.K_NIGHT_LEVEL, Timers.LEVEL_DEF, changed))));
        return p;
    }

    private Overlay.Page dimPage() {
        int dim = prefs.getInt(Timers.K_DIM, 0);
        Overlay.Page p = new Overlay.Page("額外調暗");
        overlayPermissionRow(p, "額外調暗要蓋在所有畫面上");
        for (int i = 0; i < Timers.DIM_PCT.length; i++) {
            final int v = i;
            p.radio(i == 0 ? "不調暗" : "調暗 " + Timers.DIM_PCT[i] + "%", dim == i, () -> {
                setPref(Timers.K_DIM, v);
                filterChanged();
            });
        }
        return p;
    }

    /** 鬧鐘不能蓋在其他 App 上時，由桌面顯示提示 */
    private void showAlarmDialog() {
        final View v = Timers.noticeView(this, Timers.alarmTime(prefs), false, () -> {
            Timers.stopRing();
            overlay.close();
        });
        overlay.showDialog(v, dp(400), Timers::stopRing);
        v.requestFocus();
    }

    // ---------- 外觀 ----------

    /** 讀外觀設定，算出背景上的底色 */
    private void loadTheme() {
        bg = prefs.getInt(K_UI_BG, Color.BLACK) | 0xFF000000;
        int mode = prefs.getInt(K_UI_MODE, UI_MODE_DARK);
        lightUi = mode == 1 || (mode == 0 && systemLight());
        surface = blend(bg, Color.WHITE, lightUi ? 0.85f : 0.15f);
        raised = blend(bg, Color.WHITE, lightUi ? 1f : 0.25f);
        focusC = prefs.getInt(K_UI_FOCUS, 0) == 1 ? prefs.getInt(K_UI_FOCUS_COLOR, FG_PRESETS[3]) : Color.WHITE;
        textC = prefs.getInt(K_UI_TEXT, 0) == 1 ? prefs.getInt(K_UI_TEXT_COLOR, Color.WHITE) : null;
        symC = prefs.getInt(K_UI_SYM, 0) == 1 ? prefs.getInt(K_UI_SYM_COLOR, Color.WHITE) : null;
        zoomOn = prefs.getBoolean(K_UI_ZOOM, true);
        glowOn = prefs.getBoolean(K_UI_GLOW, false);
        outline = prefs.getInt(K_UI_OUTLINE, 0);
        labelsOn = prefs.getBoolean(K_UI_LABELS, false);
        Overlay.setLight(lightUi);
        Overlay.slideIn = prefs.getBoolean(K_UI_SLIDE, true);
    }

    /** 系統目前是亮色（沒有設定深色模式時當成暗色） */
    private boolean systemLight() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_NO;
    }

    /** 外觀設定變了：重算顏色、換背景，首頁全部重畫，面板換成新的配色 */
    private void themeChanged() {
        // 面板開著時，焦點在關面板時用 tag 找回；沒開（例如系統切換深色模式）就在這裡找回
        final String keep = overlay.isShowing() ? null : focusedTag();
        int old = bg;
        loadTheme();
        applyBg(old);
        renderHeader();
        rowsChanged();
        overlay.restyle();
        if (keep != null) handler.post(() -> {
            if (!restoreFocus(keep)) focusDefault();
        });
    }

    /** 換背景顏色；打開「背景顏色漸變」時慢慢變過去 */
    private void applyBg(int from) {
        if (bgAnim != null) bgAnim.cancel();
        bgAnim = null;
        if (from != bg && prefs.getBoolean(K_UI_BG_ANIM, false)) {
            bgAnim = ValueAnimator.ofArgb(from, bg);
            bgAnim.setDuration(600);
            bgAnim.addUpdateListener(a -> bgDrawable.setColor((int) a.getAnimatedValue()));
            bgAnim.start();
        } else {
            bgDrawable.setColor(bg);
        }
    }

    private String bgName() {
        for (int i = 0; i < BG_PRESETS.length; i++) if (BG_PRESETS[i] == bg) return BG_NAMES[i];
        return "自訂顏色";
    }

    /** 背景：直接開色盤（上面一排是預設色） */
    private void pickBackground() {
        pickColor("背景顏色", bg, BG_PRESETS, false, c -> {
            setPref(K_UI_BG, c);
            themeChanged();
        });
    }

    /**
     * 從面板開色盤；色盤關掉後重新打開面板，回到原本的頁和列。
     * backOne：回到上一頁（從「顏色」這類單選頁選了自訂顏色，選好就回到它的上一頁）
     */
    private void pickColor(String title, int initial, int[] presets, boolean backOne, IntConsumer done) {
        final Deque<Overlay.Page> snap = overlay.snapshot();
        if (backOne && snap.size() > 1) snap.pop();
        Runnable reopen = () -> {
            // 被重畫過的元件拿不到焦點：先把焦點放回齒輪，面板關掉時才會回到這裡
            if (!restoreFocus("bar:gear")) focusDefault();
            overlay.reopen(snap);
        };
        ColorPicker.show(this, overlay, title, initial, presets, c -> {
            done.accept(c);
            reopen.run();
        }, reopen);
    }

    /** 淺色／深色模式：單選，選好回到上一頁 */
    private Overlay.Page uiModePage() {
        int mode = prefs.getInt(K_UI_MODE, UI_MODE_DARK);
        Overlay.Page p = new Overlay.Page("淺色／深色模式").preview();
        for (int i = 0; i < UI_MODE_NAMES.length; i++) {
            final int v = i;
            p.radio(UI_MODE_NAMES[i], mode == i, () -> {
                setPref(K_UI_MODE, v);
                themeChanged();
                overlay.back();
            });
            if (i == 0) p.sub("電視目前是" + (systemLight() ? "淺色" : "深色"));
            if (i == 1) p.sub("卡片、狀態列和設定面板改成淺色");
        }
        return p;
    }

    private Overlay.Page fgColorsPage() {
        Overlay.Page p = new Overlay.Page("文字與圖示顏色").preview()
                .row(R.drawable.ic_format_color_text, "文字顏色", UI_TEXT_NAMES[prefs.getInt(K_UI_TEXT, 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::textColorPage)));
        if (textC != null) p.swatch(textC);
        p.sub("自動：依底色深淺用白字或深色字");
        p.row(R.drawable.ic_style, "圖示顏色", UI_SYM_NAMES[prefs.getInt(K_UI_SYM, 0)],
                Overlay.T_MORE, () -> overlay.push(Overlay.of(this::symColorPage)));
        if (symC != null) p.swatch(symC);
        p.sub("狀態列、「＋」、輸入來源的圖示");
        return p;
    }

    private Overlay.Page textColorPage() {
        return colorModePage("文字顏色", UI_TEXT_NAMES, K_UI_TEXT, K_UI_TEXT_COLOR, Color.WHITE);
    }

    private Overlay.Page symColorPage() {
        return colorModePage("圖示顏色", UI_SYM_NAMES, K_UI_SYM, K_UI_SYM_COLOR, Color.WHITE);
    }

    private Overlay.Page focusColorPage() {
        return colorModePage("選取顏色", UI_FOCUS_NAMES, K_UI_FOCUS, K_UI_FOCUS_COLOR, FG_PRESETS[3]);
    }

    /** 兩個選項的顏色頁：第一個是預設，第二個「自訂顏色」開色盤；色盤關掉後回到上一頁（「文字與圖示顏色」或「選取效果」） */
    private Overlay.Page colorModePage(String title, String[] names, String modeKey, String colorKey, int def) {
        int cur = prefs.getInt(modeKey, 0);
        return new Overlay.Page(title)
                .radio(names[0], cur == 0, () -> {
                    setPref(modeKey, 0);
                    themeChanged();
                    overlay.back();
                })
                .radio(names[1], cur == 1, () -> pickColor(title, prefs.getInt(colorKey, def), FG_PRESETS, true,
                        c -> {
                            prefs.edit().putInt(colorKey, c).putInt(modeKey, 1).apply();
                            themeChanged();
                        }))
                .swatch(prefs.getInt(colorKey, def))
                .sub("選一個預設色，或在色圖上自己調");
    }

    private Overlay.Page effectsPage() {
        int zoom = prefs.getInt(K_UI_MEDIA_ZOOM, MEDIA_ZOOM_DEFAULT);
        Overlay.Page p = new Overlay.Page("選取效果").preview()
                .row(R.drawable.ic_focus, "選取顏色", UI_FOCUS_NAMES[prefs.getInt(K_UI_FOCUS, 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::focusColorPage)))
                .swatch(focusC)
                .sub("選到時的外框、光暈和按鈕底色")
                .toggle(R.drawable.ic_zoom_in, "選到時放大", zoomOn, () -> {
                    setPref(K_UI_ZOOM, !zoomOn);
                    themeChanged();
                })
                .sub("App 卡片、節目卡片和按鈕");
        if (zoomOn) {
            p.row(R.drawable.ic_aspect_ratio, "節目卡片放大比例", mediaZoomName(zoom),
                    Overlay.T_MORE, () -> overlay.push(Overlay.of(this::mediaZoomPage)))
                    .sub("繼續觀看、推薦的卡片");
        }
        p.toggle(R.drawable.ic_flare, "選取光暈", glowOn, () -> {
                    setPref(K_UI_GLOW, !glowOn);
                    themeChanged();
                })
                .sub("選到的卡片四周發出選取顏色的光")
                .row(R.drawable.ic_crop_free, "選取外框", OUTLINE_NAMES[outline], Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(() -> choicePage("選取外框", OUTLINE_NAMES,
                                K_UI_OUTLINE, 0, this::themeChanged))));
        return p;
    }

    private Overlay.Page motionPage() {
        Overlay.Page p = new Overlay.Page("動畫")
                .row(R.drawable.ic_rocket_launch, "開啟 App 時", LAUNCH_NAMES[prefs.getInt(K_UI_LAUNCH, 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("開啟 App 時",
                                LAUNCH_NAMES, K_UI_LAUNCH, 0, () -> { }))));
        if (animationsOff()) p.sub("電視的動畫縮放已關閉，轉場都看不到");
        p.toggle(R.drawable.ic_view_sidebar, "面板從右側滑入", Overlay.slideIn, () -> {
                    setPref(K_UI_SLIDE, !Overlay.slideIn);
                    loadTheme();
                    overlay.refresh();
                })
                .sub(ValueAnimator.areAnimatorsEnabled() ? "設定面板和 App 選單從右邊滑進來、滑出去"
                        : "電視的動畫已關閉，看不到滑動")
                .toggle(R.drawable.ic_wallpaper, "背景顏色漸變", prefs.getBoolean(K_UI_BG_ANIM, false), () -> {
                    setPref(K_UI_BG_ANIM, !prefs.getBoolean(K_UI_BG_ANIM, false));
                    overlay.refresh();
                })
                .sub(ValueAnimator.areAnimatorsEnabled() ? "換背景顏色時慢慢變過去"
                        : "電視的動畫已關閉，看不到漸變");
        return p;
    }

    /** 放大後是原本的幾 %（MEDIA_ZOOM 存的是多放大幾 %，顯示成 103% 這種寫法才不會被看成縮小） */
    private static String mediaZoomName(int i) {
        return i == 0 ? "不放大" : (100 + MEDIA_ZOOM[i]) + "%";
    }

    private Overlay.Page mediaZoomPage() {
        String[] names = new String[MEDIA_ZOOM.length];
        for (int i = 0; i < names.length; i++) names[i] = mediaZoomName(i);
        return choicePage("節目卡片放大比例", names, K_UI_MEDIA_ZOOM, MEDIA_ZOOM_DEFAULT, this::rowsChanged);
    }

    /** 系統的轉場動畫縮放是 0（只讀，不改） */
    private boolean animationsOff() {
        try {
            return Settings.Global.getFloat(getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) == 0f;
        } catch (Exception e) {
            return false;
        }
    }

    /** 「顯示 App 名稱」打開時：卡片下面加一行名稱，一起放進直的容器（焦點還是在卡片上） */
    private View cell(View card, String label, int w, int h, int on) {
        if (!labelsOn) return card;
        LinearLayout col = box(LinearLayout.VERTICAL);
        col.addView(card, new LinearLayout.LayoutParams(w, h));
        TextView t = text(14, fg(on, 0xDD), false);
        t.setText(label);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(4), dp(8), dp(4), 0);
        col.addView(t, new LinearLayout.LayoutParams(w, dp(LABEL_DP)));
        return col;
    }

    private int labelH() {
        return labelsOn ? dp(LABEL_DP) : 0;
    }

    private void setPref(String key, boolean v) {
        prefs.edit().putBoolean(key, v).apply();
    }

    private void setPref(String key, int v) {
        prefs.edit().putInt(key, v).apply();
    }

    /** 改了狀態列設定：重畫狀態列和目前這一頁 */
    private void sbChanged() {
        renderHeader();
        overlay.refresh();
    }

    /** 單選頁選好之後：重畫狀態列、回上一頁 */
    private void sbPicked() {
        renderHeader();
        overlay.back();
    }

    private Overlay.Page statusBarPage() {
        final boolean show = sbShow(), bg = prefs.getBoolean(K_SB_BG, true);
        int count = 0;
        for (String[] c : SB_CONTENT) if (sbContent(c[0])) count++;
        int tint = prefs.getInt(K_SB_TINT, 0);
        Overlay.Page p = new Overlay.Page("頂端狀態列").preview()
                .toggle(R.drawable.ic_visibility, "顯示狀態列", show, () -> {
                    setPref(K_SB_SHOW, !show);
                    sbChanged();
                })
                .sub("關掉後，在 App 長按選單打開設定")
                .section("位置與內容")
                .row(R.drawable.ic_align_center, "位置", SB_ALIGN_NAMES[prefs.getInt(K_SB_ALIGN, 2)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::sbAlignPage)))
                .row(R.drawable.ic_checklist, "顯示內容", count + " 項",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::sbContentPage)))
                .row(R.drawable.ic_schedule, "時間格式", prefs.getBoolean(K_SB_24H, true) ? "24 小時制" : "12 小時制",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::sbTimePage)))
                .row(R.drawable.ic_focus, "只在選到時出現", sbFocusSummary(),
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::sbFocusPage)))
                .section("背景")
                .toggle(R.drawable.ic_crop_square, "顯示背景", bg, () -> {
                    setPref(K_SB_BG, !bg);
                    sbChanged();
                })
                .row(R.drawable.ic_rounded_corner, "形狀", SB_SHAPE_NAMES[prefs.getInt(K_SB_SHAPE, 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::sbShapePage)))
                .row(R.drawable.ic_palette, "顏色", SB_TINT_NAMES[tint],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(this::sbTintPage)));
        if (tint == 3) p.swatch(sbTint());
        p.section("")
                .row(R.drawable.ic_restart, "重設狀態列", null, Overlay.T_NONE, () -> {
                    SharedPreferences.Editor ed = prefs.edit();
                    for (String k : prefs.getAll().keySet()) {
                        if (k.startsWith("sb_")) ed.remove(k);
                    }
                    ed.apply();
                    sbChanged();
                    Toast.makeText(this, "狀態列已回到預設", Toast.LENGTH_SHORT).show();
                });
        return p;
    }

    /** 單選頁：選好後呼叫 pick（傳入第幾個），再回上一頁 */
    private Overlay.Page choicePage(String title, String[] names, int cur, IntConsumer pick) {
        Overlay.Page p = new Overlay.Page(title);
        for (int i = 0; i < names.length; i++) {
            final int v = i;
            p.radio(names[i], cur == i, () -> {
                pick.accept(v);
                overlay.back();
            });
        }
        return p;
    }

    /** 單選頁，存成 int 設定；changed 是存好之後要重畫的東西 */
    private Overlay.Page choicePage(String title, String[] names, String key, int def, Runnable changed) {
        return choicePage(title, names, prefs.getInt(key, def), v -> {
            setPref(key, v);
            changed.run();
        });
    }

    private Overlay.Page sbAlignPage() {
        return choicePage("位置", SB_ALIGN_NAMES, K_SB_ALIGN, 2, this::renderHeader);
    }

    private Overlay.Page sbContentPage() {
        boolean h24 = prefs.getBoolean(K_SB_24H, true);
        Overlay.Page p = new Overlay.Page("顯示內容");
        for (int i = 0; i < SB_CONTENT.length; i++) {
            final String id = SB_CONTENT[i][0];
            final boolean on = sbContent(id);
            p.toggle(SB_CONTENT_ICONS[i], SB_CONTENT[i][1], on, () -> {
                setPref("sb_c_" + id, !on);
                sbChanged();
            });
            if (id.equals("ampm") && h24) p.sub("時間格式是 12 小時制才會顯示");
        }
        return p;
    }

    private Overlay.Page sbTimePage() {
        boolean h24 = prefs.getBoolean(K_SB_24H, true);
        return new Overlay.Page("時間格式")
                .radio("24 小時制（例如 18:30）", h24, () -> {
                    setPref(K_SB_24H, true);
                    sbPicked();
                })
                .radio("12 小時制（例如 下午 6:30）", !h24, () -> {
                    setPref(K_SB_24H, false);
                    sbPicked();
                });
    }

    private String sbFocusSummary() {
        if (prefs.getBoolean(K_SB_FOCUS_ALL, false)) return "整條";
        int n = 0;
        for (String[] f : SB_FOCUS) if (sbFocusOnly(f[0])) n++;
        return n == 0 ? "關" : n + " 項";
    }

    private Overlay.Page sbFocusPage() {
        final boolean all = prefs.getBoolean(K_SB_FOCUS_ALL, false);
        Overlay.Page p = new Overlay.Page("只在選到時出現")
                .toggle(R.drawable.ic_visibility, "整條狀態列", all, () -> {
                    setPref(K_SB_FOCUS_ALL, !all);
                    sbChanged();
                })
                .sub("平常看不到，往上移到狀態列時才出現")
                .section("個別");
        for (int i = 0; i < SB_FOCUS.length; i++) {
            final String id = SB_FOCUS[i][0];
            final boolean on = sbFocusOnly(id);
            p.toggle(SB_FOCUS_ICONS[i], SB_FOCUS[i][1], on, () -> {
                setPref("sb_f_" + id, !on);
                sbChanged();
            });
        }
        return p;
    }

    private Overlay.Page sbShapePage() {
        return choicePage("形狀", SB_SHAPE_NAMES, K_SB_SHAPE, 0, this::renderHeader);
    }

    private Overlay.Page sbTintPage() {
        return tintPage("狀態列背景顏色", K_SB_TINT, K_SB_TINT_COLOR, this::renderHeader);
    }

    /** 背景顏色單選頁；選「自訂顏色」開色盤，色盤關掉後回到上一頁 */
    private Overlay.Page tintPage(String pickerTitle, String modeKey, String colorKey, Runnable changed) {
        int cur = prefs.getInt(modeKey, 0);
        Overlay.Page p = new Overlay.Page("顏色");
        for (int i = 0; i < SB_TINT_NAMES.length; i++) {
            final int v = i;
            if (v == 3) {
                p.radio(SB_TINT_NAMES[i], cur == i, () -> pickColor(pickerTitle,
                        prefs.getInt(colorKey, TINT_PRESETS[2]), TINT_PRESETS, true, c -> {
                            prefs.edit().putInt(colorKey, c).putInt(modeKey, 3).apply();
                            changed.run();
                        }));
                p.swatch(prefs.getInt(colorKey, TINT_PRESETS[2]));
                p.sub("選一個預設色，或在色圖上自己調");
            } else {
                p.radio(SB_TINT_NAMES[i], cur == i, () -> {
                    setPref(modeKey, v);
                    changed.run();
                    overlay.back();
                });
            }
        }
        return p;
    }

    /**
     * 面板換成對話框（改標題、挑 App）之前記下目前的每一頁；跑回傳的 Runnable 時關掉對話框、重新打開面板，
     * 回到原本的頁、捲動位置和選取的列。tag：面板之後關掉時焦點要回到的元件
     */
    private Runnable reopenPanel(final String tag) {
        final Deque<Overlay.Page> snap = overlay.snapshot();
        return () -> {
            overlay.close(false);
            // 被重畫過的元件拿不到焦點：先把焦點放回打開面板的元件，面板關掉時才會回到這裡
            if (!restoreFocus(tag)) focusDefault();
            overlay.reopen(snap);
        };
    }

    // ---------- 設定面板：列 ----------

    private Overlay.Page rowsPage() {
        Overlay.Page p = new Overlay.Page("分類").preview().section("顯示與順序");
        for (final String id : rowOrder()) {
            p.row(rowIcon(id), rowName(id), rowShown(id) ? "顯示" : "隱藏",
                    Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> rowPage(id))));
        }
        p.row(R.drawable.ic_add, "新增分類", null, Overlay.T_MORE, () -> startRowDraft(null, null))
                .sub("建立新的 App 分類，自己挑要放的 App")
                .section("")
                .row(R.drawable.ic_restart, "重設所有分類", null, Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(this::resetRowsPage)));
        return p;
    }

    private Overlay.Page rowPage(String id) {
        switch (id) {
            case "cw": return mediaRowPage(CW);
            case "rc": return mediaRowPage(RC);
            case "fav": return favPage();
            case "lt": return simpleRowPage("lt", "直播電視", R.drawable.ic_live_tv, K_LT_SHOW, K_LT_NAME,
                    "電視直播 App 掃描到的頻道；需要「電視節目資料」權限");
            case "in": return simpleRowPage("in", "輸入來源", R.drawable.ic_input, K_IN_SHOW, K_IN_NAME,
                    "HDMI 等輸入來源，按下就切過去");
            default: return appRowPage(id);
        }
    }

    /** 每一列設定頁上的「往上移」「往下移」 */
    private void moveRows(Overlay.Page p, final String id) {
        moveRows(p, id, null);
    }

    /** d 不是 null 時是「新增分類」頁：在還沒存的順序裡移 */
    private void moveRows(Overlay.Page p, final String id, final RowDraft d) {
        List<String> order = d != null ? d.order : rowOrder();
        int i = order.indexOf(id);
        if (i > 0) {
            p.row(R.drawable.ic_arrow_upward, "往上移", null, Overlay.T_NONE, () -> moveRow(id, -1, d))
                    .sub("目前在「" + rowName(order.get(i - 1)) + "」下面");
        }
        if (i >= 0 && i < order.size() - 1) {
            p.row(R.drawable.ic_arrow_downward, "往下移", null, Overlay.T_NONE, () -> moveRow(id, 1, d))
                    .sub("目前在「" + rowName(order.get(i + 1)) + "」上面");
        }
    }

    private void moveRow(String id, int delta, RowDraft d) {
        List<String> order = d != null ? d.order : rowOrder();
        int i = order.indexOf(id), j = i + delta;
        if (i < 0 || j < 0 || j >= order.size()) return;
        Collections.swap(order, i, j);
        if (d == null) {
            saveRowOrder(order);
            rowsChanged();
        }
        overlay.refresh();
    }

    /** 分類列、自訂列的開關：重畫分類列和目前這一頁 */
    private Runnable rowFlip(final String key, final boolean cur) {
        return () -> {
            setPref(key, !cur);
            renderApps();
            overlay.refresh();
        };
    }

    // 放 App 的分類的設定：已存在的分類直接讀寫設定（row_<id>_<鍵>）；「新增分類」頁讀寫 RowDraft，按儲存才寫進設定

    private boolean rowB(RowDraft d, String id, String k, boolean def) {
        if (d != null) return d.vals.get(k) instanceof Boolean ? (Boolean) d.vals.get(k) : def;
        return prefs.getBoolean(rk(id, k), def);
    }

    private int rowI(RowDraft d, String id, String k, int def) {
        if (d != null) return d.vals.get(k) instanceof Integer ? (Integer) d.vals.get(k) : def;
        return prefs.getInt(rk(id, k), def);
    }

    /** 單選的值：新增中的分類先記著（單選頁返回時會重畫），已存在的分類直接存並重畫首頁 */
    private void rowSet(RowDraft d, String id, String k, int v) {
        if (d != null) {
            d.vals.put(k, v);
            return;
        }
        setPref(rk(id, k), v);
        renderApps();
    }

    private Runnable rowFlip(final RowDraft d, final String id, final String k, final boolean cur) {
        if (d == null) return rowFlip(rk(id, k), cur);
        return () -> {
            d.vals.put(k, !cur);
            overlay.refresh();
        };
    }

    private Overlay.Page appRowPage(final String id) {
        return appRowPage(id, null);
    }

    /** d 不是 null 時是「新增分類」頁：選項和已存在的分類一樣，最下面換成儲存、取消 */
    private Overlay.Page appRowPage(final String id, final RowDraft d) {
        final boolean show = rowB(d, id, "show", true), title = rowB(d, id, "title", true);
        final boolean loop = rowB(d, id, "loop", false), pos = rowB(d, id, "pos", false);
        final int arr = rowI(d, id, "arr", 0), per = rowI(d, id, "per", APPS_PER_ROW);
        final int sort = rowI(d, id, "sort", FAV_SORT_MANUAL);
        Overlay.Page p = new Overlay.Page(d != null ? "新增分類" : rowName(id))
                .toggle(R.drawable.ic_visibility, "在首頁顯示", show, rowFlip(d, id, "show", show));
        moveRows(p, id, d);
        p.section("內容")
                .row(R.drawable.ic_edit, "標題", d != null ? d.name : rowName(id), Overlay.T_MORE,
                        () -> {
                            if (d != null) renameRowDraft();
                            else renameRow(id);
                        });
        if (d != null) {
            p.row(R.drawable.ic_add, "加入 App", d.pkgs.isEmpty() ? "還沒選" : "已選 " + d.pkgs.size() + " 個",
                            Overlay.T_MORE, this::pickRowDraftApps)
                    .sub("從其他分類移過來，至少選 1 個");
        } else {
            p.row(R.drawable.ic_add, "加入 App", "目前 " + appsInRow(id).size() + " 個", Overlay.T_MORE,
                            () -> pickRowApps(id))
                    .sub("從其他分類移過來；要移出去，在 App 上長按選「移到其他分類」");
        }
        p.row(R.drawable.ic_sort, "排序方式", FAV_SORT_NAMES[sort],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("排序方式",
                                FAV_SORT_NAMES, rowI(d, id, "sort", FAV_SORT_MANUAL), v -> rowSet(d, id, "sort", v)))))
                .sub("手動才能在長按選單左右移")
                .section("版面")
                .toggle(R.drawable.ic_title, "顯示標題", title, rowFlip(d, id, "title", title))
                .row(R.drawable.ic_view_module, "排列方式", APP_ARR_NAMES[arr], Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(() -> choicePage("排列方式",
                                APP_ARR_NAMES, rowI(d, id, "arr", 0), v -> rowSet(d, id, "arr", v)))))
                .sub("一排：只顯示一排，多的往右捲")
                .row(R.drawable.ic_aspect_ratio, "每排 App 數", per + " 個", Overlay.T_MORE,
                        () -> overlay.push(Overlay.of(() -> choicePage("每排 App 數",
                                counts(APP_PER_ROW_OPTIONS, "個"),
                                indexOf(APP_PER_ROW_OPTIONS, rowI(d, id, "per", APPS_PER_ROW)),
                                v -> rowSet(d, id, "per", APP_PER_ROW_OPTIONS[v])))))
                .sub("數字越小，卡片越大");
        if (arr == 1) {
            p.toggle(R.drawable.ic_repeat, "循環捲動", loop, rowFlip(d, id, "loop", loop))
                    .sub("最後一個再往右，回到第一個")
                    .toggle(R.drawable.ic_numbered, "顯示第幾個", pos, rowFlip(d, id, "pos", pos))
                    .sub("選到這個分類時，標題後面顯示「3／12」這樣的位置");
        }
        if (d != null) {
            p.section("")
                    .row(R.drawable.ic_check, "儲存", null, Overlay.T_NONE, this::saveRowDraft)
                    .sub(d.pkgs.isEmpty() ? "選好 App 才能儲存" : "建立分類，把選好的 App 移過去")
                    .row(R.drawable.ic_close, "取消", null, Overlay.T_NONE, this::leaveRowDraft)
                    .onBack(this::leaveRowDraft);
        } else if (!TOOLS_ROW.equals(id)) {
            p.section("").row(R.drawable.ic_delete, "刪除這個分類", null, Overlay.T_MORE,
                    () -> overlay.push(Overlay.of(() -> deleteRowPage(id))));
        }
        return p;
    }

    /** 確認頁：先放「取消」，免得一按就刪 */
    private Overlay.Page deleteRowPage(final String id) {
        return new Overlay.Page("刪除「" + rowName(id) + "」？")
                .row(R.drawable.ic_close, "取消", null, Overlay.T_NONE, overlay::back)
                .row(R.drawable.ic_delete, "刪除", null, Overlay.T_NONE, () -> {
                    deleteRow(id);
                    overlay.back();
                    overlay.back();
                })
                .sub(id.startsWith("u") ? "裡面的 App 會移到「電視與工具」"
                        : "裡面的 App 會移到「電視與工具」，之後新裝的同類 App 也放那裡");
    }

    private void deleteRow(String id) {
        String name = rowName(id);
        for (AppEntry e : appsInRow(id)) setAppRow(e.pkg, TOOLS_ROW);
        List<String> order = rowOrder();
        order.remove(id);
        SharedPreferences.Editor ed = prefs.edit();
        ed.putString(K_ROWS, TextUtils.join(",", order));
        if (id.startsWith("c")) {
            List<String> del = split(prefs.getString(K_ROWS_DEL, ""));
            del.add(id);
            ed.putString(K_ROWS_DEL, TextUtils.join(",", del));
        }
        for (String k : prefs.getAll().keySet()) if (k.startsWith("row_" + id + "_")) ed.remove(k);
        ed.apply();
        // 移到「電視與工具」時，原本自動分類就在這一列的不用記；列刪掉之後要重新算一次
        Map<String, String> m = appRowMap();
        for (AppEntry e : apps) if (TOOLS_ROW.equals(m.get(e.pkg))) setAppRow(e.pkg, TOOLS_ROW);
        rowsChanged();
        Toast.makeText(this, "已刪除「" + name + "」", Toast.LENGTH_SHORT).show();
    }

    // ---------- 新增分類：先填好再按儲存，誤按「新增分類」不會多出空的分類 ----------

    /** 「新增分類」頁還沒存的內容 */
    private static final class RowDraft {
        /** 分類設定的鍵和預設值，同已存在的分類（row_<id>_<鍵>）；儲存時只寫跟預設不同的 */
        static final Object[][] DEFAULTS = {{"show", true}, {"title", true}, {"loop", false}, {"pos", false},
                {"arr", 0}, {"per", APPS_PER_ROW}, {"sort", FAV_SORT_MANUAL}};

        String id, name;   // id：存好後的代號（u + 流水號），先拿來在順序裡佔位
        LinkedHashSet<String> pkgs = new LinkedHashSet<>();
        final Map<String, Object> vals = new HashMap<>();
        List<String> order;   // 含這個新分類的順序
        String fromPkg;   // 從 App 選單進來的：這個 App 先勾好，存好後關掉面板、選回它
        String initState;

        RowDraft() {
            for (Object[] kv : DEFAULTS) vals.put((String) kv[0], kv[1]);
        }

        String state() {
            StringBuilder sb = new StringBuilder(name).append('|').append(pkgs).append('|').append(order.indexOf(id));
            for (Object[] kv : DEFAULTS) sb.append('|').append(vals.get(kv[0]));
            return sb.toString();
        }

        boolean changed() {
            return !state().equals(initState);
        }
    }

    private RowDraft rowDraft;

    /** 打開「新增分類」頁。after：接在哪個分類後面（null 時接在最後一個 App 分類後面）；from：從 App 選單進來時的那個 App */
    private void startRowDraft(String after, AppEntry from) {
        RowDraft d = new RowDraft();
        int seq = prefs.getInt(K_ROWS_SEQ, 0) + 1;
        d.id = "u" + seq;
        d.name = "自訂分類 " + seq;
        d.order = rowOrder();
        int at = after != null ? d.order.indexOf(after) + 1 : 0;
        if (at <= 0) {
            at = d.order.size();
            for (int i = 0; i < d.order.size(); i++) if (isAppRow(d.order.get(i))) at = i + 1;
        }
        d.order.add(at, d.id);
        if (from != null) {
            d.fromPkg = from.pkg;
            d.pkgs.add(from.pkg);
        }
        d.initState = d.state();
        rowDraft = d;
        overlay.push(Overlay.of(this::newRowPage));
    }

    private Overlay.Page newRowPage() {
        return rowDraft != null ? appRowPage(rowDraft.id, rowDraft) : new Overlay.Page("新增分類");
    }

    /** 取消或按返回鍵：改過任何一項（標題、App、順序、版面）就先問，什麼都沒改就直接離開 */
    private void leaveRowDraft() {
        if (rowDraft != null && rowDraft.changed()) {
            overlay.push(new Overlay.Page("放棄新增這個分類？")
                    .row(R.drawable.ic_edit, "繼續編輯", null, Overlay.T_NONE, overlay::back)
                    .row(R.drawable.ic_delete, "放棄", null, Overlay.T_NONE, () -> {
                        overlay.pop();
                        overlay.pop();
                        rowDraft = null;
                    })
                    .sub("這一頁改的內容都不會留下"));
        } else {
            overlay.pop();
            rowDraft = null;
        }
    }

    /** 面板換成對話框之前記下目前的頁；對話框關掉後回到這裡，焦點先放回打開面板的元件 */
    private Runnable reopenRowDraft() {
        return reopenPanel(rowDraft != null && rowDraft.fromPkg != null ? "app:" + rowDraft.fromPkg : "bar:gear");
    }

    private void renameRowDraft() {
        final RowDraft d = rowDraft;
        if (d == null) return;
        editTextDialog("標題", d.name, name -> {
            if (!name.isEmpty()) d.name = name;
        }, reopenRowDraft());
    }

    private void pickRowDraftApps() {
        final RowDraft d = rowDraft;
        if (d == null) return;
        final Runnable reopen = reopenRowDraft();
        showAppPicker("加入「" + d.name + "」", apps, d.pkgs, picked -> {
            d.pkgs = picked;
            reopen.run();
        }, reopen);
    }

    /** 儲存：這時才建立分類、把選好的 App 移過去 */
    private void saveRowDraft() {
        final RowDraft d = rowDraft;
        if (d == null) return;
        d.pkgs.retainAll(appMap.keySet());   // 編輯中被解除安裝的 App 不算
        if (d.pkgs.isEmpty()) {
            Toast.makeText(this, "先選要放進這個分類的 App", Toast.LENGTH_SHORT).show();
            overlay.refresh();
            return;
        }
        int seq = prefs.getInt(K_ROWS_SEQ, 0) + 1;
        String id = "u" + seq;
        List<String> order = rowOrder();
        order.add(Math.max(0, Math.min(d.order.indexOf(d.id), order.size())), id);   // 放在新增頁上移好的位置
        SharedPreferences.Editor ed = prefs.edit().putInt(K_ROWS_SEQ, seq)
                .putString(K_ROWS, TextUtils.join(",", order)).putString(rk(id, "name"), d.name);
        for (Object[] kv : RowDraft.DEFAULTS) {
            Object v = d.vals.get(kv[0]);
            if (v == null || v.equals(kv[1])) continue;
            if (v instanceof Boolean) ed.putBoolean(rk(id, (String) kv[0]), (Boolean) v);
            else ed.putInt(rk(id, (String) kv[0]), (Integer) v);
        }
        ed.apply();
        for (String pkg : d.pkgs) setAppRow(pkg, id);
        rowDraft = null;
        rowsChanged();
        Toast.makeText(this, "已新增「" + d.name + "」", Toast.LENGTH_SHORT).show();
        if (d.fromPkg != null) {
            overlay.close();
            if (!restoreFocus("app:" + d.fromPkg)) focusDefault();
        } else {
            overlay.pop(rowOrder().indexOf(id));   // 回到「分類」頁，選到剛新增的分類
        }
    }

    private Overlay.Page resetRowsPage() {
        return new Overlay.Page("重設所有分類？")
                .row(R.drawable.ic_close, "取消", null, Overlay.T_NONE, overlay::back)
                .row(R.drawable.ic_restart, "重設", null, Overlay.T_NONE, () -> {
                    resetRows();
                    overlay.back();
                })
                .sub("分類的順序與開關、新增的分類、各分類的設定和 App 放在哪個分類都回到預設（重新自動分類）；"
                        + "常用裡的 App 和繼續觀看等分類的細項設定不變");
    }

    private void resetRows() {
        SharedPreferences.Editor ed = prefs.edit();
        for (String k : prefs.getAll().keySet()) if (k.startsWith("row_")) ed.remove(k);
        for (String k : new String[]{K_ROWS, K_ROWS_DEL, K_APP_ROWS, CW.k("show"), RC.k("show"),
                K_FAV_SHOW, K_LT_SHOW, K_IN_SHOW}) {
            ed.remove(k);
        }
        ed.apply();
        rowsChanged();
        Toast.makeText(this, "分類已回到預設", Toast.LENGTH_SHORT).show();
    }

    /** 改列名：置中的對話框，按 OK 叫出鍵盤 */
    private void renameRow(final String id) {
        editTextDialog("標題", rowName(id), name -> {
            if (!name.isEmpty()) prefs.edit().putString(rk(id, "name"), name).apply();
            renderApps();
        }, reopenPanel("bar:gear"));
    }

    /**
     * 輸入一行文字的置中對話框，按 OK 叫出鍵盤。按「完成」或鍵盤的完成鍵：去掉前後空白的文字交給 onSave，再跑 reopen；
     * 返回鍵直接跑 reopen
     */
    private void editTextDialog(String titleText, String initial, final Consumer<String> onSave, final Runnable reopen) {
        LinearLayout box = box(LinearLayout.VERTICAL);
        int in = dp(Overlay.INSET_DP);
        box.setPadding(in, in, in, in);
        LinearLayout top = box(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = overlay.text(22, Overlay.TEXT, true);
        title.setText(titleText);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView done = doneButton();
        top.addView(done, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(Overlay.ROW_DP)));
        box.addView(top);

        final EditText et = new EditText(this);
        et.setText(initial);
        et.setSingleLine(true);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        et.setTextColor(Overlay.TEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        et.setPadding(dp(22), 0, dp(22), 0);
        et.setBackground(overlay.pill(Overlay.ACCENT_SOFT, dp(Overlay.ROW_DP / 2f)));
        et.setOnFocusChangeListener((v, has) -> v.setBackground(overlay.pill(
                has ? Overlay.FOCUS_FILL : Overlay.ACCENT_SOFT, dp(Overlay.ROW_DP / 2f))));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(Overlay.ROW_DP));
        elp.topMargin = dp(20);
        box.addView(et, elp);

        final Runnable save = () -> {
            String name = et.getText().toString().trim();
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(et.getWindowToken(), 0);
            onSave.accept(name);
            reopen.run();
        };
        et.setOnEditorActionListener((v, action, ev) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            save.run();
            return true;
        });
        done.setOnClickListener(v -> save.run());
        overlay.showDialog(box, Math.round(overlay.screenW() * 0.5f), reopen);
        et.requestFocus();
        et.post(() -> {
            et.selectAll();   // 直接打字就取代原本的文字
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .showSoftInput(et, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    /** 「加入 App」：列出不在這一列的 App，勾了就移過來 */
    private void pickRowApps(final String id) {
        List<AppEntry> cands = new ArrayList<>();
        for (AppEntry e : apps) if (!rowOf(e).equals(id)) cands.add(e);
        if (cands.isEmpty()) {
            Toast.makeText(this, "所有 App 都已經在這個分類了", Toast.LENGTH_SHORT).show();
            return;
        }
        final Runnable reopen = reopenPanel("bar:gear");
        showAppPicker("加入「" + rowName(id) + "」", cands, new LinkedHashSet<String>(), picked -> {
            for (String pkg : picked) setAppRow(pkg, id);
            renderApps();
            reopen.run();
        }, reopen);
    }

    /** App 選單的「移到其他列」 */
    private Overlay.Page moveToRowPage(final AppEntry e) {
        String cur = rowOf(e);
        Overlay.Page p = new Overlay.Page("移到其他分類");
        for (final String id : rowOrder()) {
            if (!isAppRow(id)) continue;
            p.radio(rowName(id) + (rowShown(id) ? "" : "（隱藏中）"), id.equals(cur),
                    () -> after(() -> moveAppTo(e.pkg, id)));
        }
        // 新分類接在原本那個分類後面；這個 App 先勾好，按儲存才建立
        p.row(R.drawable.ic_add, "新增分類並移過去", null, Overlay.T_MORE, () -> startRowDraft(cur, e));
        return p;
    }

    private void moveAppTo(String pkg, String id) {
        setAppRow(pkg, id);
        renderApps();
        if (!restoreFocus("app:" + pkg)) focusDefault();
    }

    /** 改了常用列的設定：重畫常用列和目前這一頁 */
    private Runnable favFlip(final String key, final boolean cur) {
        return () -> {
            setPref(key, !cur);
            renderDock(null);
            overlay.refresh();
        };
    }

    private Overlay.Page favPage() {
        final boolean show = prefs.getBoolean(K_FAV_SHOW, true), pin = prefs.getBoolean(K_FAV_PIN, false);
        final boolean plus = prefs.getBoolean(K_FAV_PLUS, true), name = prefs.getBoolean(K_FAV_NAME, false);
        final boolean bg = prefs.getBoolean(K_FAV_BG, true), fit = prefs.getBoolean(K_FAV_FIT, false);
        final int pinRows = prefs.getInt(K_FAV_PIN_ROWS, 1);
        int tint = prefs.getInt(K_FAV_TINT, 0);
        Overlay.Page p = new Overlay.Page("常用")
                .toggle(R.drawable.ic_star, "在首頁顯示", show, favFlip(K_FAV_SHOW, show));
        moveRows(p, "fav");
        p.toggle(R.drawable.ic_vertical_align_bottom, "固定在畫面底部", pin, favFlip(K_FAV_PIN, pin))
                .sub("推到第一個畫面的最下面");
        if (pin) {
            p.row(R.drawable.ic_view_stream, "連同上方幾個分類一起推", pinRows + " 個", Overlay.T_NONE, () -> {
                setPref(K_FAV_PIN_ROWS, pinRows % 3 + 1);
                renderDock(null);
                overlay.refresh();
            }).sub("上面的分類也一起推下去，按 OK 切換");
        }
        p.section("內容")
                .row(R.drawable.ic_apps, "編輯 App", getFavs().size() + " 個", Overlay.T_MORE,
                        () -> showFavPicker(true))
                .row(R.drawable.ic_sort, "排序方式", FAV_SORT_NAMES[prefs.getInt(K_FAV_SORT, FAV_SORT_MANUAL)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("排序方式",
                                FAV_SORT_NAMES, K_FAV_SORT, FAV_SORT_MANUAL, () -> renderDock(null)))))
                .sub("手動才能在長按選單左右移")
                .toggle(R.drawable.ic_add, "顯示「＋」按鈕", plus, favFlip(K_FAV_PLUS, plus))
                .section("版面")
                .toggle(R.drawable.ic_title, "顯示標題", name, favFlip(K_FAV_NAME, name))
                .row(R.drawable.ic_view_module, "排列方式", FAV_ARR_NAMES[prefs.getInt(K_FAV_ARR, FAV_ARR_SINGLE)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("排列方式",
                                FAV_ARR_NAMES, K_FAV_ARR, FAV_ARR_SINGLE, () -> renderDock(null)))))
                .row(R.drawable.ic_align_center, "對齊", SB_ALIGN_NAMES[prefs.getInt(K_FAV_ALIGN, 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("對齊",
                                SB_ALIGN_NAMES, K_FAV_ALIGN, 0, () -> renderDock(null)))))
                .section("背景")
                .toggle(R.drawable.ic_crop_square, "顯示背景", bg, favFlip(K_FAV_BG, bg))
                .row(R.drawable.ic_rounded_corner, "形狀", FAV_SHAPE_NAMES[prefs.getInt(K_FAV_SHAPE, 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("形狀",
                                FAV_SHAPE_NAMES, K_FAV_SHAPE, 0, () -> renderDock(null)))))
                .row(R.drawable.ic_palette, "顏色", SB_TINT_NAMES[tint],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> tintPage("常用的背景顏色",
                                K_FAV_TINT, K_FAV_TINT_COLOR, () -> renderDock(null)))));
        if (tint == 3) p.swatch(tintColor(K_FAV_TINT, K_FAV_TINT_COLOR));
        p.toggle(R.drawable.ic_fit_screen, "背景貼齊 App", fit, favFlip(K_FAV_FIT, fit))
                .sub("背景只包住 App，位置照「對齊」")
                .section("")
                .row(R.drawable.ic_restart, "重設常用的設定", null, Overlay.T_NONE, () -> {
                    SharedPreferences.Editor ed = prefs.edit();
                    for (String k : prefs.getAll().keySet()) if (k.startsWith("fav_")) ed.remove(k);
                    ed.apply();
                    renderDock(null);
                    overlay.refresh();
                    Toast.makeText(this, "常用的設定已回到預設（裡面的 App 保留）", Toast.LENGTH_SHORT).show();
                });
        return p;
    }

    /** 直播電視、輸入來源：只有開關和列名 */
    private Overlay.Page simpleRowPage(String id, String title, int icon, String showKey, String nameKey,
                                       String hint) {
        final boolean show = prefs.getBoolean(showKey, false), name = prefs.getBoolean(nameKey, true);
        Overlay.Page p = new Overlay.Page(title)
                .toggle(icon, "在首頁顯示", show, flip(showKey, show))
                .sub(hint);
        moveRows(p, id);
        return p.section("版面")
                .toggle(R.drawable.ic_title, "顯示標題", name, flip(nameKey, name));
    }

    private static String[] counts(int[] options, String unit) {
        String[] out = new String[options.length];
        for (int i = 0; i < options.length; i++) out[i] = options[i] + " " + unit;
        return out;
    }

    private static int indexOf(int[] options, int v) {
        for (int i = 0; i < options.length; i++) if (options[i] == v) return i;
        return -1;
    }

    private boolean mediaShow(MediaRow m) {
        return prefs.getBoolean(m.k("show"), m.defShow);
    }

    /** 改了媒體卡列的設定：重畫那幾列和目前這一頁 */
    private void mediaChanged() {
        refreshMedia();
        overlay.refresh();
    }

    private Runnable flip(final String key, final boolean cur) {
        return () -> {
            setPref(key, !cur);
            mediaChanged();
        };
    }

    private Overlay.Page mediaRowPage(final MediaRow m) {
        final int max = prefs.getInt(m.k("max"), 10), per = prefs.getInt(m.k("per_row"), 3);
        Overlay.Page p = new Overlay.Page(m.name)
                .toggle(m.icon, "在首頁顯示", mediaShow(m), flip(m.k("show"), mediaShow(m)));
        moveRows(p, m.kp);
        return p.section("內容")
                .row(R.drawable.ic_view_carousel, "最多張數", max + " 張",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("最多張數",
                                counts(MEDIA_MAX_OPTIONS, "張"),
                                indexOf(MEDIA_MAX_OPTIONS, prefs.getInt(m.k("max"), 10)), v -> {
                                    setPref(m.k("max"), MEDIA_MAX_OPTIONS[v]);
                                    refreshMedia();
                                }))))
                .sub(m.maxHint)
                .toggle(R.drawable.ic_crop_portrait, "直式海報", prefs.getBoolean(m.k("portrait"), false),
                        flip(m.k("portrait"), prefs.getBoolean(m.k("portrait"), false)))
                .sub("改用直的海報，一個畫面放兩倍張數")
                .row(R.drawable.ic_grid_view, "每個畫面張數", per + " 張",
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("每個畫面張數",
                                counts(MEDIA_PER_ROW_OPTIONS, "張"),
                                indexOf(MEDIA_PER_ROW_OPTIONS, prefs.getInt(m.k("per_row"), 3)), v -> {
                                    setPref(m.k("per_row"), MEDIA_PER_ROW_OPTIONS[v]);
                                    refreshMedia();
                                }))))
                .sub("一個畫面寬放幾張橫式海報，多的往右捲")
                .toggle(R.drawable.ic_text_fields, "顯示節目名稱", prefs.getBoolean(m.k("titles"), false),
                        flip(m.k("titles"), prefs.getBoolean(m.k("titles"), false)))
                .toggle(R.drawable.ic_branding_watermark, "顯示來源 App", prefs.getBoolean(m.k("logos"), false),
                        flip(m.k("logos"), prefs.getBoolean(m.k("logos"), false)))
                .sub("卡片左上角顯示是哪個 App 的節目")
                .section("版面")
                .toggle(R.drawable.ic_title, "顯示標題", prefs.getBoolean(m.k("name"), false),
                        flip(m.k("name"), prefs.getBoolean(m.k("name"), false)))
                .row(R.drawable.ic_align_center, "對齊", SB_ALIGN_NAMES[prefs.getInt(m.k("align"), 0)],
                        Overlay.T_MORE, () -> overlay.push(Overlay.of(() -> choicePage("對齊",
                                SB_ALIGN_NAMES, m.k("align"), 0, this::refreshMedia))))
                .sub("卡片不夠一排時靠哪邊");
    }

    // ---------- 全部 App（狀態列的「全部 App」按鈕） ----------

    private void showAllApps() {
        LinearLayout box = box(LinearLayout.VERTICAL);
        int in = dp(Overlay.INSET_DP);
        box.setPadding(in, in, in, in);
        TextView title = overlay.text(22, Overlay.TEXT, true);
        title.setText("全部 App");
        box.addView(title);
        TextView sub = overlay.text(13, Overlay.MUTED, false);
        sub.setText("共 " + apps.size() + " 個");
        sub.setPadding(0, 0, 0, dp(14));
        box.addView(sub);

        final int cols = 5;
        final int dialogW = Math.round(overlay.screenW() * 0.8f);
        final int g = dp(18);
        final int tw = (dialogW - 2 * in - 2 * dp(8) - g * (cols - 1)) / cols, th = Math.round(tw * 9f / 16f);
        final float r = th * CARD_RADIUS;
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout grid = box(LinearLayout.VERTICAL);
        grid.setPadding(dp(8), dp(8), dp(8), dp(8));
        View first = null;
        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            final AppEntry e = apps.get(i);
            if (i % cols == 0) {
                row = box(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = dp(14);
                grid.addView(row, rlp);
            }
            LinearLayout col = box(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout card = new FrameLayout(this);
            card.setBackground(round(raised, r));
            card.setClipToOutline(true);
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(e.icon);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            card.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            card.setContentDescription(e.label);
            setupFocus(card, r, 1.06f);
            card.setOnClickListener(v -> {
                overlay.close(false);
                launch(e.launch);
            });
            card.setOnLongClickListener(v -> {
                showAppMenu(e, false);
                return true;
            });
            col.addView(card, new LinearLayout.LayoutParams(tw, th));
            TextView name = overlay.text(13, Overlay.TEXT, false);
            name.setText(e.label);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(tw, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(6);
            col.addView(name, nlp);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i % cols != 0) clp.leftMargin = g;
            row.addView(col, clp);
            if (first == null) first = card;
        }
        sv.addView(grid);
        int rows = (apps.size() + cols - 1) / cols;
        int contentH = rows * (th + dp(34)) + dp(16);
        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.62f);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(contentH, maxH)));
        overlay.showDialog(box, dialogW, null);
        if (first != null) first.requestFocus();
    }

    private String versionName(String pkg) {
        try {
            String v = getPackageManager().getPackageInfo(pkg, 0).versionName;
            return v != null ? v : "";
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- 繼續觀看（Watch Next） ----------

    private boolean hasTvProvider() {
        return getPackageManager().resolveContentProvider(TvContract.AUTHORITY, 0) != null;
    }

    /** 重畫繼續觀看與推薦兩列（權限提示卡只放在第一個打開的列） */
    private void refreshMedia() {
        String keep = focusedTag();
        boolean inside = keep != null && (keep.startsWith("cw:") || keep.startsWith("rc:")
                || keep.startsWith("lt:") || keep.startsWith("in:"));
        continueSlot.removeAllViews();
        recommendSlot.removeAllViews();
        boolean cw = mediaShow(CW), rc = mediaShow(RC);
        if ((cw || rc) && hasTvProvider()) {
            if (checkSelfPermission(PERM_EPG) != PackageManager.PERMISSION_GRANTED) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(4);
                lp.bottomMargin = dp(22);
                (cw ? continueSlot : recommendSlot).addView(permissionCard(cw ? "cw" : "rc"), lp);
            } else {
                if (cw) renderMediaRow(CW, continueSlot, queryWatchNext(prefs.getInt(CW.k("max"), 10)), isFirstRow("cw"));
                if (rc) renderMediaRow(RC, recommendSlot, queryPreview(prefs.getInt(RC.k("max"), 10)), isFirstRow("rc"));
            }
        }
        renderLive();
        renderInputs();
        if (inside && !restoreFocus(keep)) focusDefault();
    }

    /** 畫一列媒體卡，沒有節目就不畫；回傳有沒有畫 */
    private boolean renderMediaRow(MediaRow m, LinearLayout slot, List<WatchItem> items, boolean first) {
        if (items.isEmpty()) return false;
        if (prefs.getBoolean(m.k("name"), false)) slot.addView(rowTitle(m.name, first));
        // 每列張數是橫式卡的張數；直式卡一列放兩倍，卡片高度和橫式差不多
        boolean portrait = prefs.getBoolean(m.k("portrait"), false);
        int per = prefs.getInt(m.k("per_row"), 3);
        int n = portrait ? per * 2 : per;
        int w = (contentW - gap * (n - 1)) / n;
        int h = portrait ? Math.round(w * 1.5f) : Math.round(w * 9f / 16f);
        // 整數除法的餘數分給間距，一排卡片的右緣才會和常用列的外框對齊
        int g = n > 1 ? (contentW - w * n) / (n - 1) : 0;
        boolean titles = prefs.getBoolean(m.k("titles"), false);
        boolean logos = prefs.getBoolean(m.k("logos"), false);

        // 這列橫跨整個螢幕寬，不裁切子元件，放大的卡片才不會被切到
        HorizontalScrollView hs = hScroll(sidePad);
        hs.setClipChildren(false);
        hs.setPadding(sidePad, dp(12), sidePad, dp(18));
        hs.setFillViewport(true);   // 卡片不夠一排時，才能靠「對齊」置中或靠右
        LinearLayout row = box(LinearLayout.HORIZONTAL);
        int align = prefs.getInt(m.k("align"), 0);
        row.setGravity(Gravity.TOP | (align == 1 ? Gravity.CENTER_HORIZONTAL
                : align == 2 ? Gravity.END : Gravity.START));
        for (int i = 0; i < items.size(); i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < items.size() - 1) lp.rightMargin = g;
            row.addView(makeMediaCard(m.kp, items.get(i), w, h, portrait, titles, logos), lp);
        }
        hs.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = -sidePad;
        lp.rightMargin = -sidePad;
        slot.addView(hs, lp);
        return true;
    }

    private View permissionCard(String kp) {
        TextView t = text(17, fg(surface), false);
        t.setText((kp.equals("cw") ? "繼續觀看" : kp.equals("rc") ? "推薦" : "直播電視")
                + "：需要「電視節目資料」的讀取權限，按 OK 開啟");
        t.setPadding(dp(26), dp(16), dp(26), dp(16));
        float r = dp(26);
        t.setBackground(round(surface, r));
        t.setTag(kp + ":perm");
        setupFocus(t, r, 1.04f);
        t.setOnClickListener(v -> askEpgPermission());
        return t;
    }

    /** 列名（分類標題、繼續觀看的列名）；first 是首頁最上面那一列，上方不用多留空 */
    private TextView rowTitle(String name, boolean first) {
        TextView title = text(19, fg(bg), true);
        title.setText(name);
        title.setPadding(dp(4), first ? dp(4) : dp(24), 0, dp(14));
        return title;
    }

    private void askEpgPermission() {
        boolean asked = prefs.getBoolean(KEY_EPG_ASKED, false);
        if (asked && !shouldShowRequestPermissionRationale(PERM_EPG)) {
            // 使用者已選「不再詢問」：只能到 App 資訊裡手動開
            Toast.makeText(this, "請在「權限」裡允許讀取電視節目資料", Toast.LENGTH_LONG).show();
            openAppInfo(getPackageName());
            return;
        }
        prefs.edit().putBoolean(KEY_EPG_ASKED, true).apply();
        requestPermissions(new String[]{PERM_EPG}, REQ_EPG);
    }

    private static String col(Cursor c, String name) {
        int i = c.getColumnIndex(name);
        return i >= 0 && !c.isNull(i) ? c.getString(i) : null;
    }

    private static long colLong(Cursor c, String name) {
        int i = c.getColumnIndex(name);
        return i >= 0 && !c.isNull(i) ? c.getLong(i) : 0;
    }

    /** browsable 欄是 0 的節目或頻道不顯示（沒有這欄或是空的算可以顯示） */
    private static boolean browsable(Cursor c) {
        int i = c.getColumnIndex("browsable");
        return i < 0 || c.isNull(i) || c.getInt(i) != 0;
    }

    /** 從繼續觀看或推薦節目的一筆資料讀出卡片要用的欄位（兩個表的欄位名稱相同） */
    private static WatchItem readProgram(Cursor c) {
        WatchItem w = new WatchItem();
        w.id = colLong(c, "_id");
        w.pkg = col(c, "package_name");
        String title = col(c, "title"), ep = col(c, "episode_title");
        w.title = TextUtils.isEmpty(ep) ? (title == null ? "" : title)
                : (TextUtils.isEmpty(title) ? ep : title + " · " + ep);
        String poster = col(c, "poster_art_uri"), thumb = col(c, "thumbnail_uri");
        w.poster = TextUtils.isEmpty(poster) ? null : poster;
        w.thumb = TextUtils.isEmpty(thumb) ? null : thumb;
        long ratio = colLong(c, "poster_art_aspect_ratio");
        w.posterPortrait = ratio == TvContract.PreviewPrograms.ASPECT_RATIO_2_3
                || ratio == 5;   // 5 = 電影海報（1:1.441），framework 沒有這個常數
        w.intentUri = col(c, "intent_uri");
        w.position = colLong(c, "last_playback_position_millis");
        w.duration = colLong(c, "duration_millis");
        return w;
    }

    private List<WatchItem> queryWatchNext(int max) {
        List<WatchItem> out = new ArrayList<>();
        // 沒有 ACCESS_ALL_EPG_DATA 時不能帶 selection，篩選與排序都在這裡做
        try (Cursor c = getContentResolver().query(TvContract.WatchNextPrograms.CONTENT_URI,
                null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                if (!browsable(c)) continue;
                WatchItem w = readProgram(c);
                w.engaged = colLong(c, "last_engagement_time_utc_millis");
                out.add(w);
            }
        } catch (Exception ignored) {
        }
        Collections.sort(out, (a, b) -> Long.compare(b.engaged, a.engaged));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    /**
     * 推薦：各 App 發布到首頁的推薦頻道（預覽頻道）裡的節目。
     * 每個頻道依 weight 由高到低，再輪流各取一個，每個 App 都排得到前面。
     */
    private List<WatchItem> queryPreview(int max) {
        Map<Long, List<WatchItem>> byChannel = new LinkedHashMap<>();
        try (Cursor c = getContentResolver().query(TvContract.Channels.CONTENT_URI, null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                // 頻道的 browsable 只有系統桌面能改；Google TV 不在首頁放各 App 的頻道，
                // 電視上的頻道可能都是 0，所以頻道不看這欄，只篩節目
                if (!TvContract.Channels.TYPE_PREVIEW.equals(col(c, "type"))) continue;
                byChannel.put(colLong(c, "_id"), new ArrayList<WatchItem>());
            }
        } catch (Exception ignored) {
        }
        List<WatchItem> out = new ArrayList<>();
        if (byChannel.isEmpty()) return out;
        try (Cursor c = getContentResolver().query(TvContract.PreviewPrograms.CONTENT_URI,
                null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                List<WatchItem> list = byChannel.get(colLong(c, "channel_id"));
                if (list == null || !browsable(c)) continue;
                WatchItem w = readProgram(c);
                w.engaged = colLong(c, "weight");
                list.add(w);
            }
        } catch (Exception ignored) {
        }
        for (List<WatchItem> list : byChannel.values()) {
            Collections.sort(list, (a, b) -> Long.compare(b.engaged, a.engaged));
        }
        for (int round = 0; out.size() < max; round++) {
            boolean any = false;
            for (List<WatchItem> list : byChannel.values()) {
                if (round < list.size() && out.size() < max) {
                    out.add(list.get(round));
                    any = true;
                }
            }
            if (!any) break;
        }
        return out;
    }

    // ---------- 直播電視、輸入來源 ----------

    private static final class LiveChannel {
        long id;
        String number, name;
    }

    /** 直播頻道：電視的直播 App 掃描到的頻道（推薦用的預覽頻道除外），依頻道號碼排 */
    private List<LiveChannel> queryLive() {
        List<LiveChannel> out = new ArrayList<>();
        try (Cursor c = getContentResolver().query(TvContract.Channels.CONTENT_URI, null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                if (TvContract.Channels.TYPE_PREVIEW.equals(col(c, "type"))) continue;
                LiveChannel ch = new LiveChannel();
                ch.id = colLong(c, "_id");
                ch.number = col(c, "display_number");
                ch.name = col(c, "display_name");
                out.add(ch);
            }
        } catch (Exception ignored) {
        }
        final Collator collator = Collator.getInstance(Locale.TAIWAN);
        Collections.sort(out, (a, b) -> {
            int d = Double.compare(channelNum(a.number), channelNum(b.number));
            return d != 0 ? d : collator.compare(a.name == null ? "" : a.name, b.name == null ? "" : b.name);
        });
        return out.size() > MAX_LIVE ? new ArrayList<>(out.subList(0, MAX_LIVE)) : out;
    }

    /** 頻道號碼排序用：「5-1」「12.2」這類取成 5.01、12.02，沒有號碼的排最後 */
    private static double channelNum(String n) {
        if (n == null) return Double.MAX_VALUE;
        String[] parts = n.trim().split("[-.]");
        try {
            double v = Double.parseDouble(parts[0]);
            if (parts.length > 1) v += Double.parseDouble(parts[1]) / 100.0;
            return v;
        } catch (Exception e) {
            return Double.MAX_VALUE - 1;
        }
    }

    private void renderLive() {
        liveSlot.removeAllViews();
        if (!prefs.getBoolean(K_LT_SHOW, false) || !hasTvProvider()) return;
        if (prefs.getBoolean(K_LT_NAME, true)) liveSlot.addView(rowTitle("直播電視", isFirstRow("lt")));
        if (checkSelfPermission(PERM_EPG) != PackageManager.PERMISSION_GRANTED) {
            // 繼續觀看或推薦開著的話，上面已經有一張權限提示卡
            if (mediaShow(CW) || mediaShow(RC)) liveSlot.addView(hintCard("要先允許上面的「電視節目資料」權限"));
            else liveSlot.addView(permissionCard("lt"));
            return;
        }
        List<LiveChannel> list = queryLive();
        if (list.isEmpty()) {
            liveSlot.addView(hintCard("沒有直播頻道：要先在電視的直播 App 掃描頻道"));
            return;
        }
        List<View> tiles = new ArrayList<>();
        for (final LiveChannel ch : list) {
            String label = (ch.number == null ? "" : ch.number + "  ") + (ch.name == null ? "" : ch.name);
            FrameLayout card = tileCard("lt:" + ch.id, label.trim());
            TextView t = text(18, fg(surface), true);
            t.setText(label.trim());
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(14), dp(8), dp(14), dp(8));
            card.addView(t, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            // 有台標就蓋在文字上面（載不到就留文字）
            ImageView logo = new ImageView(this);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setPadding(dp(18), dp(14), dp(18), dp(14));
            card.addView(logo, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            loadPoster(TvContract.buildChannelLogoUri(ch.id).toString(), logo, t, cardW);
            card.setOnClickListener(v -> viewUri(TvContract.buildChannelUri(ch.id), "沒有可以播放直播頻道的 App"));
            tiles.add(card);
        }
        liveSlot.addView(tileRow(tiles));
    }

    private void renderInputs() {
        inputsSlot.removeAllViews();
        if (!prefs.getBoolean(K_IN_SHOW, false)) return;
        if (prefs.getBoolean(K_IN_NAME, true)) inputsSlot.addView(rowTitle("輸入來源", isFirstRow("in")));
        final TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        List<TvInputInfo> list = new ArrayList<>();
        if (tim != null) {
            for (TvInputInfo i : tim.getTvInputList()) {
                // HDMI-CEC 裝置掛在 HDMI 埠底下，這裡只列埠本身
                if (i.getParentId() != null || i.isHidden(this)) continue;
                list.add(i);
            }
        }
        if (list.isEmpty()) {
            inputsSlot.addView(hintCard("這台電視沒有偵測到 HDMI 或其他輸入來源"));
            return;
        }
        // 電視（調諧器）排第一，其餘依名稱
        final Collator collator = Collator.getInstance(Locale.TAIWAN);
        Collections.sort(list, (a, b) -> {
            boolean ta = a.getType() == TvInputInfo.TYPE_TUNER, tb = b.getType() == TvInputInfo.TYPE_TUNER;
            if (ta != tb) return ta ? -1 : 1;
            return collator.compare(inputLabel(a), inputLabel(b));
        });
        List<View> tiles = new ArrayList<>();
        for (final TvInputInfo info : list) {
            String label = inputLabel(info);
            boolean off = tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_DISCONNECTED;
            FrameLayout card = tileCard("in:" + info.getId(), label + (off ? "（未連接）" : ""));
            LinearLayout col = box(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            ImageView icon = new ImageView(this);
            icon.setImageResource(inputIcon(info.getType()));
            icon.setColorFilter(sym(surface));
            col.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView t = text(17, fg(surface), true);
            t.setText(label);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(10), dp(8), dp(10), 0);
            col.addView(t);
            if (off) {
                TextView sub = text(13, fg(surface, 0xAA), false);
                sub.setText("未連接");
                col.addView(sub);
                col.setAlpha(0.55f);
            }
            card.addView(col, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            card.setOnClickListener(v -> openInput(info));
            tiles.add(card);
        }
        inputsSlot.addView(tileRow(tiles));
    }

    private String inputLabel(TvInputInfo i) {
        CharSequence c = null;
        try {
            c = i.loadCustomLabel(this);
            if (TextUtils.isEmpty(c)) c = i.loadLabel(this);
        } catch (Exception ignored) {
        }
        return TextUtils.isEmpty(c) ? i.getId() : c.toString();
    }

    private static int inputIcon(int type) {
        switch (type) {
            case TvInputInfo.TYPE_TUNER: return R.drawable.ic_live_tv;
            case TvInputInfo.TYPE_HDMI:
            case TvInputInfo.TYPE_DVI: return R.drawable.ic_input_hdmi;
            case TvInputInfo.TYPE_COMPONENT: return R.drawable.ic_input_component;
            case TvInputInfo.TYPE_COMPOSITE:
            case TvInputInfo.TYPE_SVIDEO:
            case TvInputInfo.TYPE_SCART: return R.drawable.ic_input_composite;
            default: return R.drawable.ic_input;
        }
    }

    /** 切到輸入來源：HDMI 這類直通輸入用系統定義的網址；調諧器開它的頻道清單（未在電視上驗證） */
    private void openInput(TvInputInfo info) {
        Uri uri = info.isPassthroughInput()
                ? TvContract.buildChannelUriForPassthroughInput(info.getId())
                : TvContract.buildChannelsUriForInput(info.getId());
        viewUri(uri, "沒有可以切換輸入來源的 App");
    }

    private void viewUri(Uri uri, String failMsg) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    launchOpts());
        } catch (Exception e) {
            Toast.makeText(this, failMsg, Toast.LENGTH_SHORT).show();
        }
    }

    /** 直播頻道、輸入來源的卡片：和 App 卡片同大小的灰底卡 */
    private FrameLayout tileCard(String tag, String desc) {
        FrameLayout card = new FrameLayout(this);
        float r = cardH * CARD_RADIUS;
        card.setBackground(round(surface, r));
        card.setClipToOutline(true);
        card.setTag(tag);
        card.setContentDescription(desc);
        setupFocus(card, r, 1.08f);
        return card;
    }

    /** 一排可以往右捲的卡片（和 App 卡片同大小、同間距） */
    private View tileRow(List<View> tiles) {
        HorizontalScrollView hs = hScroll(sidePad);
        hs.setClipChildren(false);
        hs.setPadding(sidePad, dp(4), sidePad, dp(18));
        LinearLayout row = box(LinearLayout.HORIZONTAL);
        for (int i = 0; i < tiles.size(); i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, cardH);
            if (i < tiles.size() - 1) lp.rightMargin = gap;
            row.addView(tiles.get(i), lp);
        }
        hs.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = -sidePad;
        lp.rightMargin = -sidePad;
        hs.setLayoutParams(lp);
        return hs;
    }

    /** 列裡的說明文字（不能選到） */
    private TextView hintCard(String msg) {
        TextView t = text(16, fg(bg, 0xBB), false);
        t.setText(msg);
        t.setPadding(dp(4), dp(4), 0, dp(18));
        return t;
    }

    /** 卡片圖：直式卡優先用直式海報；橫式卡遇到直式海報（裁成 16:9 不好看）改用橫式縮圖 */
    private static String cardImage(WatchItem w, boolean portrait) {
        if (portrait) return w.poster != null && (w.posterPortrait || w.thumb == null) ? w.poster : w.thumb;
        return w.poster == null || (w.posterPortrait && w.thumb != null) ? w.thumb : w.poster;
    }

    private View makeMediaCard(String kp, final WatchItem w, int cw, int ch, boolean portrait, boolean titles,
                               boolean logos) {
        FrameLayout card = new FrameLayout(this);
        card.setTag(kp + ":" + w.id);
        float r = dp(16);
        card.setBackground(round(surface, r));
        card.setClipToOutline(true);
        AppEntry app = w.pkg == null ? null : appMap.get(w.pkg);
        String name = !TextUtils.isEmpty(w.title) ? w.title : app != null ? app.label : "";
        card.setContentDescription(name);

        TextView title = text(17, fg(surface), true);
        title.setText(name);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(18), dp(12), dp(18), dp(12));
        card.addView(title, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (logos && app != null) {
            // App 標誌：左上角放一張小的 App 卡片（和首頁的 App 卡片同一張圖）
            ImageView logo = new ImageView(this);
            logo.setImageBitmap(app.icon);
            logo.setScaleType(ImageView.ScaleType.FIT_XY);
            int lw = Math.min(dp(64), cw / 3), lh = Math.round(lw * 9f / 16f);
            logo.setBackground(round(raised, lh * CARD_RADIUS));
            logo.setClipToOutline(true);
            logo.setElevation(dp(2));
            Overlay.plainShadow(logo);
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(lw, lh, Gravity.TOP | Gravity.START);
            llp.leftMargin = dp(10);
            llp.topMargin = dp(10);
            card.addView(logo, llp);
        }

        if (w.duration > 0 && w.position > 0) {
            float frac = Math.min(1f, w.position / (float) w.duration);
            int barW = cw - dp(28);
            FrameLayout track = new FrameLayout(this);
            track.setBackground(round(0x55FFFFFF, dp(2)));
            View fill = new View(this);
            fill.setBackground(round(Color.WHITE, dp(2)));
            track.addView(fill, new FrameLayout.LayoutParams(Math.max(dp(4), Math.round(barW * frac)),
                    ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(barW, dp(4),
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            tlp.bottomMargin = dp(12);
            card.addView(track, tlp);
        }

        loadPoster(cardImage(w, portrait), iv, title, cw);
        setupFocus(card, r, mediaScale());
        card.setOnClickListener(v -> launchWatch(w));

        LinearLayout col = box(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.addView(card, new LinearLayout.LayoutParams(cw, ch));
        if (titles) {
            TextView t = text(15, fg(bg, 0xDD), false);
            t.setText(name);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(4), 0, dp(4), 0);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(cw, ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = dp(10);
            col.addView(t, tl);
        }
        return col;
    }

    private void launchWatch(WatchItem w) {
        if (!TextUtils.isEmpty(w.intentUri)) {
            try {
                Intent i = Intent.parseUri(w.intentUri, Intent.URI_INTENT_SCHEME);
                // 外部資料組出來的 Intent：不轉交本 App 的 URI 權限
                i.setSelector(null);
                i.setFlags((i.getFlags() & ~(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i, launchOpts());
                return;
            } catch (Exception ignored) {
            }
        }
        AppEntry e = w.pkg == null ? null : appMap.get(w.pkg);
        if (e != null) launch(e.launch);
        else Toast.makeText(this, "無法開啟這個節目", Toast.LENGTH_SHORT).show();
    }

    private void loadPoster(final String uri, final ImageView iv, final View title, final int targetW) {
        if (TextUtils.isEmpty(uri)) return;
        iv.setTag(uri);
        Bitmap cached = posterCache.get(uri);
        if (cached != null) {
            iv.setImageBitmap(cached);
            title.setVisibility(View.GONE);
            return;
        }
        try {
            io.execute(() -> {
                final Bitmap b = decodeUri(this, uri, targetW);
                handler.post(() -> {
                    if (b == null) return;
                    posterCache.put(uri, b);
                    if (uri.equals(iv.getTag())) {
                        iv.setImageBitmap(b);
                        title.setVisibility(View.GONE);
                    }
                });
            });
        } catch (Exception ignored) {
        }
    }

    /** 讀圖並縮到寬度接近 targetW（螢幕保護程式也用） */
    static Bitmap decodeUri(Context ctx, String uri, int targetW) {
        byte[] data = readAll(ctx, uri);
        if (data == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= targetW) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        o2.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
    }

    private static byte[] readAll(Context ctx, String uri) {
        InputStream in = null;
        HttpURLConnection conn = null;
        try {
            Uri u = Uri.parse(uri);
            String s = u.getScheme();
            if ("http".equals(s) || "https".equals(s)) {
                conn = (HttpURLConnection) new URL(uri).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                in = conn.getInputStream();
            } else {
                in = ctx.getContentResolver().openInputStream(u);
            }
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 8 * 1024 * 1024) return null;   // 太大的圖不載
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
            if (conn != null) conn.disconnect();
        }
    }

    // ---------- 常用 App（dock） ----------

    private List<String> getFavs() {
        List<String> out = new ArrayList<>();
        for (String s : prefs.getString(KEY_FAVS, "").split(",")) {
            if (!s.isEmpty() && !out.contains(s)) out.add(s);
        }
        return out;
    }

    private void saveFavs(List<String> favs) {
        prefs.edit().putString(KEY_FAVS, TextUtils.join(",", favs)).apply();
    }

    /** 常用列裡的 App，依「排序方式」排好（已解除安裝或停用的不列） */
    private List<AppEntry> favEntries() {
        List<AppEntry> out = new ArrayList<>();
        for (String pkg : getFavs()) {
            AppEntry e = appMap.get(pkg);
            if (e != null) out.add(e);
        }
        int sort = prefs.getInt(K_FAV_SORT, FAV_SORT_MANUAL);
        if (sort == 0) {
            final Collator collator = Collator.getInstance(Locale.TAIWAN);
            Collections.sort(out, (a, b) -> collator.compare(a.label, b.label));
        } else if (sort == 1) {
            final Map<String, Long> used = lastUsed();
            Collections.sort(out, (a, b) -> {
                Long ua = used.get(a.pkg), ub = used.get(b.pkg);
                return Long.compare(ub == null ? 0 : ub, ua == null ? 0 : ua);   // 沒開過的維持手動順序
            });
        }
        return out;
    }

    private int alignGravity(String key, int def) {
        int a = prefs.getInt(key, def);
        return a == 1 ? Gravity.CENTER_HORIZONTAL : a == 2 ? Gravity.END : Gravity.START;
    }

    /** 常用列外框的圓角：標準是和卡片同心的圓角 */
    private float dockRadius(int frameH) {
        switch (prefs.getInt(K_FAV_SHAPE, 0)) {
            case 1: return frameH / 2f;
            case 2: return dp(10);
            case 3: return dp(3);
            default: return concentric(dockH * CARD_RADIUS, dockPad);
        }
    }

    /** 「固定在畫面底部」時，被推到底部的那一組最上面一列（沒有固定就是 null） */
    private View pinGroupStart() {
        if (!prefs.getBoolean(K_FAV_PIN, false) || dockSlot == null || dockSlot.getChildCount() == 0) return null;
        View start = dockSlot;
        int more = prefs.getInt(K_FAV_PIN_ROWS, 1) - 1;
        // 常用列上面的列（狀態列不算）由下往上數，空的列跳過
        List<String> order = rowOrder();
        for (int i = order.indexOf("fav") - 1; i >= 0 && more > 0; i--) {
            LinearLayout v = slotOf(order.get(i));
            if (v.getChildCount() == 0) continue;
            start = v;
            more--;
        }
        return start;
    }

    private void renderDock(String focusTag) {
        String keep = focusTag != null ? focusTag : focusedTag();
        boolean inside = focusTag != null || (keep != null && keep.startsWith("fav:"));
        dockSlot.removeAllViews();

        List<View> cards = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (prefs.getBoolean(K_FAV_SHOW, true)) {
            for (AppEntry e : favEntries()) {
                cards.add(makeAppCard(e, "fav:" + e.pkg, true));
                names.add(e.label);
            }
            if (prefs.getBoolean(K_FAV_PLUS, true)) {
                cards.add(makePlusCard());
                names.add("加入常用");
            }
        }
        if (cards.isEmpty()) {
            if (inside) focusDefault();
            return;
        }
        if (prefs.getBoolean(K_FAV_NAME, false)) dockSlot.addView(rowTitle("常用", isFirstRow("fav")));

        int arr = prefs.getInt(K_FAV_ARR, FAV_ARR_SINGLE);
        int gravity = alignGravity(K_FAV_ALIGN, 0);
        boolean fit = prefs.getBoolean(K_FAV_FIT, false);
        int edge = dp(4);
        boolean frameBg = prefs.getBoolean(K_FAV_BG, true);
        int on = frameBg ? tintColor(K_FAV_TINT, K_FAV_TINT_COLOR) : bg;   // 名稱放在外框上
        int cellH = dockH + labelH();
        ViewGroup frame;
        int frameH;
        if (arr == FAV_ARR_SINGLE) {
            // 單列：裁在框裡（App 多到要捲動時不跑出框外），
            // 所以框本身 clipToPadding，卡片放大的空間改由內層列的 padding 預留
            HorizontalScrollView h = hScroll(dockPad);
            h.setClipToPadding(true);
            h.setFillViewport(!fit);
            h.setPadding(edge, edge, edge, edge);
            LinearLayout row = box(LinearLayout.HORIZONTAL);
            row.setGravity(gravity);
            row.setPadding(dockPad - edge, dockPad - edge, dockPad - edge, dockPad - edge);
            for (int i = 0; i < cards.size(); i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dockW, cellH);
                if (i < cards.size() - 1) lp.rightMargin = gap;
                row.addView(cell(cards.get(i), names.get(i), dockW, dockH, on), lp);
            }
            h.addView(row);
            frame = h;
            frameH = cellH + 2 * dockPad;
        } else {
            // 格狀：一排 5 個往下排；直列：一排 1 個
            int per = arr == 0 ? APPS_PER_ROW : 1;
            LinearLayout col = box(LinearLayout.VERTICAL);
            col.setPadding(dockPad, dockPad, dockPad, dockPad);
            LinearLayout row = null;
            for (int i = 0; i < cards.size(); i++) {
                if (i % per == 0) {
                    row = box(LinearLayout.HORIZONTAL);
                    row.setGravity(gravity);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            fit ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.gravity = gravity;
                    if (i > 0) rlp.topMargin = gap;
                    col.addView(row, rlp);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dockW, cellH);
                if (i % per != 0) lp.leftMargin = gap;
                row.addView(cell(cards.get(i), names.get(i), dockW, dockH, on), lp);
            }
            frame = col;
            int lines = (cards.size() + per - 1) / per;
            frameH = lines * cellH + (lines - 1) * gap + 2 * dockPad;
        }
        if (frameBg) frame.setBackground(round(on, dockRadius(frameH)));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                fit ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.gravity = gravity;
        dockSlot.addView(frame, flp);
        if (inside && !restoreFocus(keep) && !restoreFocus("fav:+")) focusDefault();
    }

    private View makePlusCard() {
        FrameLayout card = new FrameLayout(this);
        card.setTag("fav:+");
        float r = dockH * CARD_RADIUS;
        card.setBackground(round(raised, r));
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_add);
        iv.setImageTintList(ColorStateList.valueOf(sym(raised)));
        card.addView(iv, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
        setupFocus(card, r, 1.08f);
        card.setOnClickListener(v -> showFavPicker());
        return card;
    }

    /**
     * 按「＋」：置中的對話框列出還沒加入常用的 App，可以一次勾選好幾個，按「完成」才加入；
     * 返回鍵取消，常用不變。
     */
    private void showFavPicker() {
        showFavPicker(false);
    }

    /**
     * edit = false：按「＋」，只列還沒加入的 App；
     * edit = true：設定裡的「編輯 App」，列出全部 App，已在常用的先勾好，取消勾選就移除。
     */
    private void showFavPicker(final boolean edit) {
        List<String> favs = getFavs();
        final List<AppEntry> cands = new ArrayList<>();
        if (edit) {
            for (AppEntry e : favEntries()) cands.add(e);
            for (AppEntry e : apps) if (!favs.contains(e.pkg)) cands.add(e);
        } else {
            for (AppEntry e : apps) if (!favs.contains(e.pkg)) cands.add(e);
        }
        if (cands.isEmpty()) {
            Toast.makeText(this, "所有 App 都已經在常用裡了", Toast.LENGTH_SHORT).show();
            return;
        }
        LinkedHashSet<String> pre = new LinkedHashSet<>();
        if (edit) for (AppEntry e : cands) if (favs.contains(e.pkg)) pre.add(e.pkg);
        // 從設定面板打開：按完成或返回都回到常用的設定頁（原本的捲動位置和選取的列）
        final Runnable reopen = edit ? reopenPanel("bar:gear") : null;
        showAppPicker(edit ? "編輯常用" : "加入常用", cands, pre, picked -> {
            if (edit) {
                // 留下還勾著的（維持原本順序），再接上新勾的
                List<String> f = getFavs();
                f.retainAll(picked);
                for (String pkg : picked) if (!f.contains(pkg)) f.add(pkg);
                saveFavs(f);
                renderDock(null);
                reopen.run();
                return;
            }
            overlay.close();
            if (picked.isEmpty()) return;
            List<String> f = getFavs();
            String last = null;
            for (String pkg : picked) {
                if (!f.contains(pkg)) f.add(pkg);
                last = pkg;
            }
            saveFavs(f);
            renderDock("fav:" + last);
        }, edit ? reopen : null);
    }

    /** 「完成」膠囊按鈕（對話框右上角） */
    private TextView doneButton() {
        final TextView done = overlay.text(16, Overlay.TEXT, true);
        done.setText("完成");
        done.setGravity(Gravity.CENTER);
        done.setPadding(dp(26), 0, dp(26), 0);
        done.setBackground(overlay.pill(Overlay.ACCENT_SOFT, dp(Overlay.ROW_DP / 2f)));
        done.setFocusable(true);
        done.setClickable(true);
        done.setOnFocusChangeListener((v, has) -> {
            v.setBackground(overlay.pill(has ? Overlay.ACCENT : Overlay.ACCENT_SOFT, dp(Overlay.ROW_DP / 2f)));
            done.setTextColor(has ? Overlay.ON_ACCENT : Overlay.TEXT);
        });
        return done;
    }

    /**
     * 選 App 的對話框：App 卡片排一列、可多選，按「完成」把勾選的交給 onDone（由呼叫端關對話框）；
     * onBack 為 null 時返回鍵直接關閉。
     */
    private void showAppPicker(String titleText, List<AppEntry> cands, Set<String> pre,
                               final Consumer<LinkedHashSet<String>> onDone, Runnable onBack) {
        final LinkedHashSet<String> picked = new LinkedHashSet<>(pre);

        LinearLayout box = box(LinearLayout.VERTICAL);
        int in = dp(Overlay.INSET_DP);   // 「完成」在右上角，和外框同心
        box.setPadding(in, in, in, in);

        LinearLayout top = box(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = box(LinearLayout.VERTICAL);
        TextView title = overlay.text(22, Overlay.TEXT, true);
        title.setText(titleText);
        titles.addView(title);
        final TextView sub = overlay.text(13, Overlay.MUTED, false);
        final String total = "・共 " + cands.size() + " 個 App";
        sub.setText("已選 " + picked.size() + " 個" + total);
        titles.addView(sub);
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView done = doneButton();
        top.addView(done, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(Overlay.ROW_DP)));
        box.addView(top);

        View line = new View(this);
        line.setBackgroundColor(Overlay.veil(0x33));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        llp.topMargin = dp(16);
        llp.bottomMargin = dp(20);
        box.addView(line, llp);

        final int tw = Math.round(cardW * 0.72f), th = Math.round(tw * 9f / 16f);
        final float r = th * CARD_RADIUS;
        HorizontalScrollView hs = hScroll(dp(24));
        LinearLayout row = box(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(8), dp(6), dp(4));
        View firstTile = null;
        for (final AppEntry e : cands) {
            LinearLayout col = box(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            final FrameLayout card = new FrameLayout(this);
            card.setBackground(round(raised, r));
            card.setClipToOutline(true);
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(e.icon);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            card.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            final ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check);
            check.setImageTintList(ColorStateList.valueOf(Overlay.ON_ACCENT));
            check.setBackground(oval(0xE6FFFFFF));
            check.setPadding(dp(4), dp(4), dp(4), dp(4));
            check.setVisibility(picked.contains(e.pkg) ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.END);
            clp.setMargins(0, dp(6), dp(6), 0);
            card.addView(check, clp);
            card.setContentDescription(e.label);
            col.addView(card, new LinearLayout.LayoutParams(tw, th));

            final TextView name = overlay.text(13, Overlay.TEXT, false);
            name.setText(e.label);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(tw, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(8);
            col.addView(name, nlp);

            card.setFocusable(true);
            card.setClickable(true);
            card.setOnFocusChangeListener((v, has) -> {
                float s = has ? 1.06f : 1f;
                v.animate().scaleX(s).scaleY(s).setDuration(120).start();
                GradientDrawable ring = new GradientDrawable();
                ring.setColor(Color.TRANSPARENT);
                ring.setCornerRadius(r);
                ring.setStroke(dp(3), Overlay.ACCENT);
                v.setForeground(has ? ring : null);
                v.setElevation(has ? dp(10) : 0);
                Overlay.plainShadow(v);
                name.setTypeface(has ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            });
            card.setOnClickListener(v -> {
                if (!picked.remove(e.pkg)) picked.add(e.pkg);
                check.setVisibility(picked.contains(e.pkg) ? View.VISIBLE : View.GONE);
                sub.setText("已選 " + picked.size() + " 個" + total);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (firstTile != null) lp.leftMargin = dp(16);
            row.addView(col, lp);
            if (firstTile == null) firstTile = card;
        }
        hs.addView(row);
        box.addView(hs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        done.setOnClickListener(v -> onDone.accept(picked));
        overlay.showDialog(box, Math.round(overlay.screenW() * 0.74f), onBack);
        firstTile.requestFocus();
    }

    private void addFav(String pkg, boolean focusIt) {
        List<String> favs = getFavs();
        if (!favs.contains(pkg)) favs.add(pkg);
        saveFavs(favs);
        renderDock(focusIt ? "fav:" + pkg : null);
        if (!focusIt) Toast.makeText(this, "已加入常用", Toast.LENGTH_SHORT).show();
    }

    private void removeFav(String pkg, boolean fromDock) {
        List<String> favs = getFavs();
        int idx = favs.indexOf(pkg);
        if (idx < 0) return;
        favs.remove(idx);
        saveFavs(favs);
        String next = null;
        if (fromDock) {
            next = idx < favs.size() ? "fav:" + favs.get(idx)
                    : idx > 0 ? "fav:" + favs.get(idx - 1) : "fav:+";
        }
        renderDock(next);
    }

    private void moveFav(String pkg, int delta) {
        List<String> favs = getFavs();
        int i = favs.indexOf(pkg);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= favs.size()) return;
        Collections.swap(favs, i, j);
        saveFavs(favs);
        renderDock("fav:" + pkg);
    }

    /** 長按（或選單鍵）：右側滑出的 App 選單。選了一項就先關面板再執行。 */
    private void showAppMenu(final AppEntry e, final boolean inDock) {
        List<String> favs = getFavs();
        int idx = favs.indexOf(e.pkg);
        String ver = versionName(e.pkg);
        Overlay.Page p = new Overlay.Page(null)
                .header(e.icon, e.label, ver.isEmpty() ? null : "版本 " + ver)
                .section("管理");
        if (idx >= 0) {
            p.row(R.drawable.ic_star_border, "從常用移除", null, Overlay.T_NONE,
                    () -> after(() -> removeFav(e.pkg, inDock)));
        } else {
            p.row(R.drawable.ic_star, "加入常用", null, Overlay.T_NONE,
                    () -> after(() -> addFav(e.pkg, false)));
        }
        boolean manual = prefs.getInt(K_FAV_SORT, FAV_SORT_MANUAL) == FAV_SORT_MANUAL;
        if (manual && inDock && idx > 0) {
            p.row(R.drawable.ic_arrow_back, "往左移", null, Overlay.T_NONE,
                    () -> after(() -> moveFav(e.pkg, -1)));
        }
        if (manual && inDock && idx >= 0 && idx < favs.size() - 1) {
            p.row(R.drawable.ic_arrow_forward, "往右移", null, Overlay.T_NONE,
                    () -> after(() -> moveFav(e.pkg, 1)));
        }
        if (!inDock) {
            String row = rowOf(e);
            if (prefs.getInt(rk(row, "sort"), FAV_SORT_MANUAL) == FAV_SORT_MANUAL) {
                List<AppEntry> list = appsInRow(row);
                int at = -1;
                for (int k = 0; k < list.size(); k++) if (list.get(k).pkg.equals(e.pkg)) at = k;
                if (at > 0) {
                    p.row(R.drawable.ic_arrow_back, "往左移", null, Overlay.T_NONE,
                            () -> after(() -> moveInRow(e.pkg, -1)));
                }
                if (at >= 0 && at < list.size() - 1) {
                    p.row(R.drawable.ic_arrow_forward, "往右移", null, Overlay.T_NONE,
                            () -> after(() -> moveInRow(e.pkg, 1)));
                }
            }
            p.row(R.drawable.ic_move, "移到其他分類", rowName(row), Overlay.T_MORE,
                    () -> overlay.push(Overlay.of(() -> moveToRowPage(e))));
        }
        p.row(R.drawable.ic_info, "App 資訊", null, Overlay.T_EXTERNAL,
                () -> after(() -> openAppInfo(e.pkg)));
        switch (removeKind(e.pkg)) {
            case REMOVE_UNINSTALL:
                p.row(R.drawable.ic_delete, "解除安裝", null, Overlay.T_EXTERNAL, () -> after(() -> uninstall(e.pkg)));
                break;
            case REMOVE_UPDATES:
                p.row(R.drawable.ic_delete, "解除安裝更新", null, Overlay.T_EXTERNAL, () -> after(() -> uninstall(e.pkg)))
                        .sub("電視內建的 App：回到出廠時的版本，App 的資料會清掉");
                break;
            case REMOVE_DISABLE:
                p.row(R.drawable.ic_block, "停用", null, Overlay.T_EXTERNAL, () -> after(() -> openAppInfo(e.pkg)))
                        .sub("電視內建的 App 不能解除安裝。會打開系統的 App 資訊，在那裡按「停用」");
                break;
        }
        if (!sbShow()) {
            // 狀態列關著時齒輪看不到，從這裡打開桌面設定
            p.section("桌面")
                    .row(R.drawable.ic_settings, "桌面設定", null, Overlay.T_MORE,
                            () -> overlay.push(Overlay.of(this::settingsPage)));
        }
        overlay.showPage(p);
    }

    private static final int REMOVE_NONE = 0, REMOVE_UNINSTALL = 1, REMOVE_UPDATES = 2, REMOVE_DISABLE = 3;

    /**
     * App 選單最下面放哪一項，和系統 App 資訊頁的按鈕一致（Android TV 設定的 UninstallPreference、EnableDisablePreference）：
     * 自己裝的 App 解除安裝；電視內建、更新過的 App 解除安裝更新；電視內建、沒更新過的 App 系統不讓解除安裝（確認後顯示失敗），
     * 桌面也沒有權限直接停用別的 App，所以打開系統的 App 資訊讓使用者停用。系統的 App 資訊頁沒有停用按鈕的（見 canDisable）不放。
     */
    private int removeKind(String pkg) {
        if (pkg.equals(getPackageName())) return REMOVE_NONE;
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0) return REMOVE_UNINSTALL;
            if ((ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return REMOVE_UPDATES;
            return canDisable(pkg) ? REMOVE_DISABLE : REMOVE_NONE;
        } catch (PackageManager.NameNotFoundException ex) {
            return REMOVE_NONE;
        }
    }

    /**
     * 系統的 App 資訊頁有沒有停用按鈕。Android TV 設定不讓停用桌面，和跟系統同一個簽章的 App（例如電視的設定）；
     * 設定另外還排除權限控制器、列印服務等，這些都不是首頁上的 App，這裡不檢查
     */
    private boolean canDisable(String pkg) {
        PackageManager pm = getPackageManager();
        if (pm.checkSignatures("android", pkg) == PackageManager.SIGNATURE_MATCH) return false;
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : pm.queryIntentActivities(home, 0)) {
            if (pkg.equals(ri.activityInfo.packageName)) return false;
        }
        return true;
    }

    /** 開系統的解除安裝確認畫面（要 REQUEST_DELETE_PACKAGES 權限，裝的時候自動給） */
    private void uninstall(String pkg) {
        try {
            startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) {
            Toast.makeText(this, "無法開啟解除安裝畫面，改開 App 資訊", Toast.LENGTH_SHORT).show();
            openAppInfo(pkg);
        }
    }

    /** App 解除安裝了：從常用、列的分組、手動順序、最近使用和開機自動開 App 裡拿掉，重裝時當成新 App */
    private void forgetApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        SharedPreferences.Editor ed = prefs.edit();
        if (pkg.equals(prefs.getString(K_AUTO_PKG, null))) {
            // 設定頁已經把它當成「不自動開啟」，這裡一起改掉，重裝後才不會又在開機時自動打開
            ed.remove(K_AUTO_PKG);
            if (prefs.getInt(K_AUTO_MODE, 0) == 2) ed.putInt(K_AUTO_MODE, 0);
        }
        List<String> favs = getFavs();
        if (favs.remove(pkg)) ed.putString(KEY_FAVS, TextUtils.join(",", favs));
        for (String key : new String[]{K_APP_ROWS, K_LAST_USED}) {
            List<String> kept = new ArrayList<>();
            boolean had = false;
            for (String it : prefs.getString(key, "").split(";")) {
                if (it.startsWith(pkg + "=")) had = true;
                else if (!it.isEmpty()) kept.add(it);
            }
            if (had) ed.putString(key, TextUtils.join(";", kept));
        }
        for (Map.Entry<String, ?> en : prefs.getAll().entrySet()) {
            if (!en.getKey().startsWith("row_") || !en.getKey().endsWith("_order")) continue;
            List<String> order = split(String.valueOf(en.getValue()));
            if (order.remove(pkg)) ed.putString(en.getKey(), TextUtils.join(",", order));
        }
        ed.apply();
    }

    /** 關掉面板（焦點還給原本的卡片）再做事，做的事若重畫列會自己決定焦點。 */
    private void after(Runnable r) {
        overlay.close();
        r.run();
    }

    // ---------- App 清單與分類格狀列 ----------

    private int categorize(String pkg, ApplicationInfo ai) {
        if (STREAM.contains(pkg)) return CAT_STREAM;
        if (MUSIC.contains(pkg)) return CAT_MUSIC;
        if (ai != null) {
            if (ai.category == ApplicationInfo.CATEGORY_VIDEO) return CAT_STREAM;
            if (ai.category == ApplicationInfo.CATEGORY_AUDIO) return CAT_MUSIC;
            if (ai.category == ApplicationInfo.CATEGORY_GAME
                    || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0) return CAT_GAME;
        }
        return CAT_TOOLS;
    }

    private void addApps(Map<String, AppEntry> map, List<ResolveInfo> list, boolean tv, Set<String> launchers) {
        PackageManager pm = getPackageManager();
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || HIDDEN.contains(pkg) || launchers.contains(pkg) || map.containsKey(pkg)) {
                continue;
            }
            AppEntry e = new AppEntry();
            e.pkg = pkg;
            CharSequence lbl = ri.loadLabel(pm);
            e.label = lbl == null ? pkg : lbl.toString();
            // 一律只用圖示（不用 banner、不顯示名稱），所有 App 樣式一致
            e.icon = renderTile(pkg, ri, pm);
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(tv ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
            launch.setComponent(new ComponentName(pkg, ri.activityInfo.name));
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            e.launch = launch;
            e.category = categorize(pkg, ri.activityInfo.applicationInfo);
            int r = STREAM.indexOf(pkg);
            if (r < 0) r = MUSIC.indexOf(pkg);
            e.rank = r < 0 ? 1000 : r;
            map.put(pkg, e);
        }
    }

    private List<AppEntry> loadApps() {
        PackageManager pm = getPackageManager();
        Map<String, AppEntry> map = new LinkedHashMap<>();
        // 其他桌面不放在首頁（它們的設定入口也是一個 App）
        Set<String> launchers = new HashSet<>();
        for (ResolveInfo ri : otherLaunchers()) launchers.add(ri.activityInfo.packageName);
        Intent tv = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        addApps(map, pm.queryIntentActivities(tv, 0), true, launchers);
        Intent phone = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        addApps(map, pm.queryIntentActivities(phone, 0), false, launchers);
        List<AppEntry> list = new ArrayList<>(map.values());
        final Collator collator = Collator.getInstance(Locale.TAIWAN);
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                if (a.rank != b.rank) return a.rank - b.rank;
                return collator.compare(a.label, b.label);
            }
        });
        return list;
    }

    private void reloadApps() {
        appsDirty = false;
        apps = loadApps();
        appMap.clear();
        for (AppEntry e : apps) appMap.put(e.pkg, e);
        renderApps();
        renderDock(null);
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String t : s.split(",")) if (!t.isEmpty()) out.add(t);
        return out;
    }

    private static boolean isAppRow(String id) {
        return id.matches("c[0-3]") || id.matches("u\\d+");
    }

    /** 首頁各列由上到下的順序（狀態列不算）。清單裡少了的預設列（沒被刪的）補在最後 */
    private List<String> rowOrder() {
        List<String> del = split(prefs.getString(K_ROWS_DEL, ""));
        List<String> out = new ArrayList<>();
        for (String id : split(prefs.getString(K_ROWS, DEFAULT_ROWS))) {
            if (out.contains(id) || del.contains(id)) continue;
            if (isAppRow(id) || split(DEFAULT_ROWS).contains(id)) out.add(id);
        }
        for (String id : split(DEFAULT_ROWS)) if (!out.contains(id) && !del.contains(id)) out.add(id);
        return out;
    }

    private void saveRowOrder(List<String> order) {
        prefs.edit().putString(K_ROWS, TextUtils.join(",", order)).apply();
    }

    /** 分類列、自訂列的設定鍵：row_列代號_項目 */
    private static String rk(String id, String item) {
        return "row_" + id + "_" + item;
    }

    private String rowName(String id) {
        switch (id) {
            case "cw": return CW.name;
            case "rc": return RC.name;
            case "fav": return "常用";
            case "lt": return "直播電視";
            case "in": return "輸入來源";
        }
        String n = prefs.getString(rk(id, "name"), null);
        if (n != null) return n;
        return id.startsWith("c") ? CATEGORY_NAMES[id.charAt(1) - '0'] : "自訂分類";
    }

    private int rowIcon(String id) {
        switch (id) {
            case "cw": return CW.icon;
            case "rc": return RC.icon;
            case "fav": return R.drawable.ic_star;
            case "lt": return R.drawable.ic_live_tv;
            case "in": return R.drawable.ic_input;
            default: return R.drawable.ic_apps;
        }
    }

    private boolean rowShown(String id) {
        switch (id) {
            case "cw": return mediaShow(CW);
            case "rc": return mediaShow(RC);
            case "fav": return prefs.getBoolean(K_FAV_SHOW, true);
            case "lt": return prefs.getBoolean(K_LT_SHOW, false);
            case "in": return prefs.getBoolean(K_IN_SHOW, false);
            default: return prefs.getBoolean(rk(id, "show"), true);
        }
    }

    /** 列的容器；分類列與自訂列第一次用到時才建 */
    private LinearLayout slotOf(String id) {
        switch (id) {
            case "cw": return continueSlot;
            case "rc": return recommendSlot;
            case "fav": return dockSlot;
            case "lt": return liveSlot;
            case "in": return inputsSlot;
        }
        LinearLayout s = appSlots.get(id);
        if (s == null) {
            s = box(LinearLayout.VERTICAL);
            appSlots.put(id, s);
        }
        return s;
    }

    /** 照目前的順序把各列的容器排進首頁（狀態列固定在最上面） */
    private void layoutRows() {
        List<String> order = rowOrder();
        appSlots.keySet().retainAll(order);
        while (pageBox.getChildCount() > 1) pageBox.removeViewAt(1);
        for (String id : order) {
            pageBox.addView(slotOf(id), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    /** 列的順序、列的組成變了：重排容器，每一列都重畫 */
    private void rowsChanged() {
        layoutRows();
        renderApps();
        renderDock(null);
        refreshMedia();
    }

    /** 這一列是不是首頁最上面看得到的那一列（列名上方不用多留空） */
    private boolean isFirstRow(String id) {
        Map<String, String> assigned = appRowMap();
        List<String> order = rowOrder();
        for (String r : order) {
            if (r.equals(id)) return true;
            if (!rowShown(r)) continue;
            if (!isAppRow(r)) return false;
            for (AppEntry e : apps) if (rowOf(e, order, assigned).equals(r)) return false;
        }
        return false;
    }

    private Map<String, String> appRowMap() {
        Map<String, String> m = new HashMap<>();
        for (String it : prefs.getString(K_APP_ROWS, "").split(";")) {
            int eq = it.indexOf('=');
            if (eq > 0) m.put(it.substring(0, eq), it.substring(eq + 1));
        }
        return m;
    }

    /** App 在哪一列：被移過就照移過的，否則照自動分類；那一列不在了就放「電視與工具」 */
    private String rowOf(AppEntry e, List<String> order, Map<String, String> assigned) {
        String r = assigned.get(e.pkg);
        if (r != null && order.contains(r)) return r;
        String auto = "c" + e.category;
        return order.contains(auto) ? auto : TOOLS_ROW;
    }

    private String rowOf(AppEntry e) {
        return rowOf(e, rowOrder(), appRowMap());
    }

    /** 把 App 移到某一列；移回它自動分類的那一列時，就不用再記 */
    private void setAppRow(String pkg, String id) {
        Map<String, String> m = appRowMap();
        AppEntry e = appMap.get(pkg);
        List<String> order = rowOrder();
        String auto = e == null ? null : order.contains("c" + e.category) ? "c" + e.category : TOOLS_ROW;
        if (id.equals(auto)) m.remove(pkg);
        else m.put(pkg, id);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> it : m.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(it.getKey()).append('=').append(it.getValue());
        }
        prefs.edit().putString(K_APP_ROWS, sb.toString()).apply();
    }

    /** 一列裡的 App，照這一列的「排序方式」排好 */
    private List<AppEntry> appsInRow(String id) {
        List<String> order = rowOrder();
        Map<String, String> assigned = appRowMap();
        List<AppEntry> out = new ArrayList<>();
        for (AppEntry e : apps) if (rowOf(e, order, assigned).equals(id)) out.add(e);
        sortApps(out, prefs.getInt(rk(id, "sort"), FAV_SORT_MANUAL), split(prefs.getString(rk(id, "order"), "")));
        return out;
    }

    /** 排序：0 名稱、1 最近使用、2 手動（manual 是手動排過的順序，沒排過的照預設順序接在後面） */
    private void sortApps(List<AppEntry> list, int sort, final List<String> manual) {
        if (sort == 0) {
            final Collator collator = Collator.getInstance(Locale.TAIWAN);
            Collections.sort(list, (a, b) -> collator.compare(a.label, b.label));
        } else if (sort == 1) {
            final Map<String, Long> used = lastUsed();
            Collections.sort(list, (a, b) -> {
                Long ua = used.get(a.pkg), ub = used.get(b.pkg);
                return Long.compare(ub == null ? 0 : ub, ua == null ? 0 : ua);
            });
        } else if (!manual.isEmpty()) {
            Collections.sort(list, (a, b) -> {
                int ia = manual.indexOf(a.pkg), ib = manual.indexOf(b.pkg);
                return Integer.compare(ia < 0 ? Integer.MAX_VALUE : ia, ib < 0 ? Integer.MAX_VALUE : ib);
            });
        }
    }

    /** 手動排序時，把 App 在它那一列裡往左（-1）或往右（1）移 */
    private void moveInRow(String pkg, int delta) {
        AppEntry e = appMap.get(pkg);
        if (e == null) return;
        String id = rowOf(e);
        List<AppEntry> list = appsInRow(id);
        int i = -1;
        for (int k = 0; k < list.size(); k++) if (list.get(k).pkg.equals(pkg)) i = k;
        int j = i + delta;
        if (i < 0 || j < 0 || j >= list.size()) return;
        Collections.swap(list, i, j);
        List<String> pkgs = new ArrayList<>();
        for (AppEntry a : list) pkgs.add(a.pkg);
        prefs.edit().putString(rk(id, "order"), TextUtils.join(",", pkgs)).apply();
        renderApps();
        restoreFocus("app:" + pkg);
    }

    private void renderApps() {
        String keep = focusedTag();
        boolean inside = keep != null && keep.startsWith("app:");
        List<String> order = rowOrder();
        for (String id : order) {
            if (!isAppRow(id)) continue;
            LinearLayout slot = slotOf(id);
            slot.removeAllViews();
            if (!rowShown(id)) continue;
            List<AppEntry> list = appsInRow(id);
            if (!list.isEmpty()) renderAppRow(id, slot, list);
        }
        if (inside && !restoreFocus(keep)) focusDefault();
    }

    /** 一列 App：格狀（一排 n 個往下排）或單列（左右捲動）；n 越小卡片越大、列越高 */
    private void renderAppRow(String id, LinearLayout slot, List<AppEntry> list) {
        int n = prefs.getInt(rk(id, "per"), APPS_PER_ROW);
        int w = (contentW - gap * (n - 1)) / n, h = Math.round(w * 9f / 16f);
        // 整數除法的餘數分給間距，一排卡片的右緣才會和其他列對齊
        int g = n > 1 ? (contentW - w * n) / (n - 1) : 0;
        final String name = rowName(id);
        final TextView title = prefs.getBoolean(rk(id, "title"), true) ? rowTitle(name, isFirstRow(id)) : null;
        if (title != null) slot.addView(title);

        List<View> cards = new ArrayList<>();
        for (AppEntry e : list) cards.add(makeAppCard(e, "app:" + e.pkg, false, h));

        if (prefs.getInt(rk(id, "arr"), 0) == 0) {
            LinearLayout row = null;
            for (int i = 0; i < cards.size(); i++) {
                if (i % n == 0) {
                    row = box(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i + n < cards.size()) rlp.bottomMargin = gap;
                    slot.addView(row, rlp);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h + labelH());
                if (i % n != n - 1) lp.rightMargin = g;
                row.addView(cell(cards.get(i), list.get(i).label, w, h, bg), lp);
            }
            return;
        }

        // 單列：橫跨整個螢幕寬左右捲動，不裁切，放大的卡片才不會被切到
        HorizontalScrollView hs = hScroll(sidePad);
        hs.setClipChildren(false);
        hs.setPadding(sidePad, dp(10), sidePad, dp(10));
        LinearLayout row = box(LinearLayout.HORIZONTAL);
        for (int i = 0; i < cards.size(); i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h + labelH());
            if (i < cards.size() - 1) lp.rightMargin = g;
            row.addView(cell(cards.get(i), list.get(i).label, w, h, bg), lp);
        }
        hs.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(-sidePad, -dp(10), -sidePad, -dp(10));
        slot.addView(hs, lp);

        final View first = cards.get(0), last = cards.get(cards.size() - 1);
        if (prefs.getBoolean(rk(id, "loop"), false) && cards.size() > 1) {
            // 循環捲動：最後一個再往右回到第一個，第一個再往左跳到最後一個
            first.setOnKeyListener((v, code, ev) -> ev.getAction() == KeyEvent.ACTION_DOWN
                    && code == KeyEvent.KEYCODE_DPAD_LEFT && last.requestFocus());
            last.setOnKeyListener((v, code, ev) -> ev.getAction() == KeyEvent.ACTION_DOWN
                    && code == KeyEvent.KEYCODE_DPAD_RIGHT && first.requestFocus());
        }
        if (title != null && prefs.getBoolean(rk(id, "pos"), false)) {
            // 顯示位置：選到這一列時，列名後面加「第幾個／共幾個」
            final int total = cards.size();
            for (int i = 0; i < total; i++) {
                final int pos = i + 1;
                final View c = cards.get(i);
                final View.OnFocusChangeListener base = c.getOnFocusChangeListener();
                c.setOnFocusChangeListener((v, has) -> {
                    base.onFocusChange(v, has);
                    if (has) title.setText(name + "　" + pos + "／" + total);
                    else row.post(() -> {
                        if (!row.hasFocus()) title.setText(name);
                    });
                });
            }
        }
    }

    private View makeAppCard(final AppEntry e, String tag, final boolean inDock) {
        return makeAppCard(e, tag, inDock, inDock ? dockH : cardH);
    }

    private View makeAppCard(final AppEntry e, String tag, final boolean inDock, int h) {
        FrameLayout card = new FrameLayout(this);
        card.setTag(tag);
        float r = h * CARD_RADIUS;
        card.setBackground(round(inDock ? raised : surface, r));
        card.setClipToOutline(true);

        ImageView iv = new ImageView(this);
        iv.setImageBitmap(e.icon);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        card.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.setContentDescription(e.label);   // 畫面上不顯示名稱，留給無障礙朗讀

        setupFocus(card, r, 1.08f);
        card.setOnClickListener(v -> launch(e.launch));
        card.setOnLongClickListener(v -> {
            showAppMenu(e, inDock);
            return true;
        });
        return card;
    }

    // ---------- App 卡片：16:9 滿版，整張是圖示底色、圖案放大置中 ----------

    /**
     * 自適應圖示的兩層（108dp）畫成卡片高度的幾倍：卡片高度約是中間的 77dp，包含一般桌面顯示的 72dp
     * （圖案本身約佔 108dp 的 45%～60%）
     */
    private static final float FG_SCALE = 1.4f;

    /**
     * 取 App 圖示做成卡片大小的圖。優先用 ICON_OVERRIDE 的自製圖示（原圖示不好看的 App），
     * 其次用 App 自己最高解析度的圖示，避免放大後模糊。
     */
    private Bitmap renderTile(String pkg, ResolveInfo ri, PackageManager pm) {
        Drawable d = null;
        Integer custom = ICON_OVERRIDE.get(pkg);
        if (custom != null) {
            try { d = getDrawable(custom); } catch (Exception ignored) { }
        }
        int res = ri.getIconResource();
        if (d == null && res != 0) {
            try {
                d = pm.getResourcesForApplication(ri.activityInfo.applicationInfo)
                        .getDrawableForDensity(res, DisplayMetrics.DENSITY_XXXHIGH, null);
            } catch (Exception ignored) { }
            if (d == null) d = iconInEnglish(pkg, res);
        }
        if (d == null) {
            try { d = ri.loadIcon(pm); } catch (Exception ignored) { }
        }
        if (d == null) d = pm.getDefaultActivityIcon();
        return makeTile(d, cardW, cardH);
    }

    /**
     * 有的 App 的圖示只有新版 Android 用的版本和英文版，舊版 Android 的中文環境讀不到，
     * 系統會改給預設圖示。這時改用英文（美國）的資源再讀一次
     */
    private Drawable iconInEnglish(String pkg, int res) {
        try {
            Configuration cf = new Configuration();
            cf.setLocale(Locale.US);
            return createPackageContext(pkg, 0).createConfigurationContext(cf).getResources()
                    .getDrawableForDensity(res, DisplayMetrics.DENSITY_XXXHIGH, null);
        } catch (Exception e) {
            return null;
        }
    }

    private Bitmap makeTile(Drawable d, int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);

        if (d instanceof AdaptiveIconDrawable) {
            // 自適應圖示的兩層都是 108dp，一般桌面只顯示中間 72dp，外圈 App 不一定有畫好
            // （例如背景層留著開發工具範本的圖案、前景層外圈有邊框）。所以兩層用同樣的比例畫，
            // 只取中間和卡片一樣高的正方形，左右再用正方形最左、最右一欄的顏色逐列延伸
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            Drawable bg = a.getBackground(), fg = a.getForeground();
            // 圖層的左上角在卡片上是 ((w - l) / 2, (h - l) / 2)；正方形放在卡片的 sx，所以正方形裡的 x 要減掉 sx
            int l = Math.round(h * FG_SCALE), sx = (w - h) / 2;
            int x = (w - l) / 2 - sx, y = (h - l) / 2;
            Bitmap sq = Bitmap.createBitmap(h, h, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(sq);
            if (bg == null) sc.drawColor(Color.WHITE);
            for (Drawable layer : new Drawable[]{bg, fg}) {
                if (layer == null) continue;
                layer.setBounds(x, y, x + l, y + l);
                layer.draw(sc);
            }
            BitmapShader edge = new BitmapShader(sq, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setTranslate(sx, 0);
            edge.setLocalMatrix(m);
            Paint p = new Paint();
            p.setShader(edge);
            c.drawRect(0, 0, w, h, p);
            sq.recycle();
            return out;
        }

        // 舊式圖示：先畫成卡片高度的正方形
        Bitmap raw = Bitmap.createBitmap(h, h, Bitmap.Config.ARGB_8888);
        Canvas rc = new Canvas(raw);
        d.setBounds(0, 0, h, h);
        d.draw(rc);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (isFullBleed(raw)) {
            // 滿版方形：左右兩邊各用圖示左右邊緣的顏色鋪滿，圖示放中間、高度和卡片一樣
            int e = Math.max(1, Math.round(h * 0.05f));
            p.setColor(raw.getPixel(e, h / 2) | 0xFF000000);
            c.drawRect(0, 0, w / 2f, h, p);
            p.setColor(raw.getPixel(h - 1 - e, h / 2) | 0xFF000000);
            c.drawRect(w / 2f, 0, w, h, p);
            c.drawBitmap(raw, (w - h) / 2f, 0, p);
        } else {
            // 圓形或四周留白：白底，圖示縮到卡片高度的 72% 置中
            c.drawColor(Color.WHITE);
            int l = Math.round(h * 0.72f);
            int x = (w - l) / 2, y = (h - l) / 2;
            d.setBounds(x, y, x + l, y + l);
            d.draw(c);
        }
        raw.recycle();
        return out;
    }

    /** 四邊中點與四角內側都不透明，視為滿版方形圖示 */
    private static boolean isFullBleed(Bitmap b) {
        int s = b.getWidth() - 1;
        int e = Math.round(s * 0.03f), k = Math.round(s * 0.12f), m = s / 2;
        int[][] pts = {{m, e}, {m, s - e}, {e, m}, {s - e, m},
                {k, k}, {s - k, k}, {k, s - k}, {s - k, s - k}};
        for (int[] p : pts) {
            if (Color.alpha(b.getPixel(p[0], p[1])) < 200) return false;
        }
        return true;
    }

    // ---------- 網路、藍牙 ----------

    /** 0 = 未連線，1 = Wi-Fi，2 = 有線，3 = 其他。 */
    private int netState() {
        try {
            Network n = cm.getActiveNetwork();
            if (n == null) return 0;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc == null) return 0;
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return 2;
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return 1;
            return 3;
        } catch (Exception e) {
            return 0;
        }
    }

    private void updateNet() {
        if (cm == null || pillNet == null) return;
        int s = netState();
        pillNet.setImageResource(s == 2 ? R.drawable.ic_ethernet : R.drawable.ic_wifi);
        pillNet.setImageAlpha(s == 0 ? 100 : 255);
    }

    /** 藍牙按鈕：開著是亮的，關著或沒有藍牙是暗的 */
    private void updateBt() {
        if (pillBt == null) return;
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        boolean on = false;
        try {
            on = a != null && a.isEnabled();
        } catch (Exception ignored) {
        }
        pillBt.setImageAlpha(on ? 255 : 100);
    }
}
