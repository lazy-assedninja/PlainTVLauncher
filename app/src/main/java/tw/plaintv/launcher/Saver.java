package tw.plaintv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 螢幕保護畫面：時鐘、海報輪播（「繼續觀看」與「推薦」的海報）或純黑。
 * 桌面閒置時蓋在首頁上，也給系統螢幕保護程式（SaverDream）用。設定存在 ss_*。
 * 時鐘每分鐘換個位置，避免烙印。
 */
final class Saver extends FrameLayout {
    static final String K_ON = "ss_on", K_AFTER = "ss_after", K_STYLE = "ss_style", K_CLOCK = "ss_clock",
            K_DIM = "ss_dim";
    static final int[] AFTER_MIN = {1, 3, 5, 10, 15, 30};
    static final String[] AFTER_NAMES = {"1 分鐘", "3 分鐘", "5 分鐘", "10 分鐘", "15 分鐘", "30 分鐘"};
    static final int AFTER_DEF = 2;
    static final int STYLE_CLOCK = 0, STYLE_POSTERS = 1, STYLE_BLACK = 2;
    static final String[] STYLE_NAMES = {"時鐘", "節目海報", "純黑"};
    static final String[] DIM_NAMES = {"標準", "暗", "更暗"};
    private static final float[] DIM = {1f, 0.6f, 0.35f};
    private static final long SLIDE_MS = 10_000;
    private static final int MAX_POSTERS = 30;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Random rnd = new Random();
    private final FrameLayout content;
    private final ImageView[] pics = new ImageView[2];
    private int front;
    private LinearLayout clock;
    private TextView time, date;
    private boolean bigClock, placed;
    private final SimpleDateFormat timeFmt, dateFmt;
    private final int style;
    private final List<String> posters = new ArrayList<>();
    private int next;
    private boolean running, shown;

    /** 閒置多久開始（毫秒） */
    static long afterMs(SharedPreferences p) {
        int i = p.getInt(K_AFTER, AFTER_DEF);
        return AFTER_MIN[i >= 0 && i < AFTER_MIN.length ? i : AFTER_DEF] * 60_000L;
    }

    Saver(Context c, SharedPreferences p) {
        super(c);
        setBackgroundColor(Color.BLACK);
        style = p.getInt(K_STYLE, STYLE_CLOCK);
        boolean h24 = p.getBoolean("sb_24h", true);   // 跟狀態列的時間格式
        timeFmt = new SimpleDateFormat(h24 ? "H:mm" : "h:mm", Locale.TAIWAN);
        dateFmt = new SimpleDateFormat(h24 ? "M月d日 EEEE" : "M月d日 EEEE  a", Locale.TAIWAN);
        content = new FrameLayout(c);
        int dim = p.getInt(K_DIM, 0);
        content.setAlpha(DIM[dim >= 0 && dim < DIM.length ? dim : 0]);
        addView(content, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (style == STYLE_POSTERS) {
            for (int i = 0; i < 2; i++) {
                ImageView iv = new ImageView(c);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setAlpha(0f);
                pics[i] = iv;
                content.addView(iv, new LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            if (p.getBoolean(K_CLOCK, true)) buildClock(false);
        } else if (style == STYLE_CLOCK) {
            buildClock(true);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** big：整個畫面只有時鐘（置中、每分鐘隨機換位置）；否則放在右下角、只小幅移動 */
    private void buildClock(boolean big) {
        bigClock = big;
        clock = new LinearLayout(getContext());
        clock.setOrientation(LinearLayout.VERTICAL);
        clock.setGravity(big ? Gravity.CENTER_HORIZONTAL : Gravity.END);
        time = new TextView(getContext());
        time.setTextColor(Color.WHITE);
        time.setTextSize(big ? 120 : 72);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        time.setIncludeFontPadding(false);
        date = new TextView(getContext());
        date.setTextColor(0xCCFFFFFF);
        date.setTextSize(big ? 30 : 22);
        if (!big) {
            // 疊在海報上要看得清楚；留邊距，陰影才不會被文字框切掉
            time.setShadowLayer(dp(8), 0, dp(1), 0x99000000);
            date.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
            time.setPadding(dp(10), 0, dp(10), dp(4));
            date.setPadding(dp(10), 0, dp(10), dp(8));
        }
        // 直式 LinearLayout 預設子元件寬度是 MATCH_PARENT，會被日期的寬度限制住，要明確給 WRAP_CONTENT
        clock.addView(time, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(big ? 12 : 4);
        clock.addView(date, lp);
        content.addView(clock, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        if (running) tick.run();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            h.removeCallbacks(this);
            if (!running || clock == null) return;
            Date now = new Date();
            time.setText(timeFmt.format(now));
            date.setText(dateFmt.format(now));
            if (!placed) {
                clock.setAlpha(0f);
                clock.post(() -> {
                    place(true);
                    clock.setAlpha(1f);
                });
            } else {
                clock.animate().alpha(0f).setDuration(400).withEndAction(() -> {
                    place(false);
                    clock.animate().alpha(1f).setDuration(400);
                });
            }
            h.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 50);
        }
    };

    private void place(boolean first) {
        int w = getWidth(), hh = getHeight(), cw = clock.getWidth(), ch = clock.getHeight();
        if (w == 0 || cw == 0) return;
        placed = true;
        int m = dp(48);
        float x, y;
        if (bigClock) {
            if (first) {
                x = (w - cw) / 2f;
                y = (hh - ch) / 2f;
            } else {
                x = m + rnd.nextInt(Math.max(1, w - cw - 2 * m));
                y = m + rnd.nextInt(Math.max(1, hh - ch - 2 * m));
            }
        } else {
            int j = first ? 0 : dp(24);
            x = w - cw - m - (j > 0 ? rnd.nextInt(j) : 0);
            y = hh - ch - m - (j > 0 ? rnd.nextInt(j) : 0);
        }
        clock.setTranslationX(x);
        clock.setTranslationY(y);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        tick.run();
        if (style == STYLE_POSTERS) loadPosters();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        running = false;
        h.removeCallbacksAndMessages(null);
        io.shutdownNow();
        for (ImageView iv : pics) if (iv != null) iv.setImageDrawable(null);
    }

    // ---------- 海報輪播 ----------

    private void loadPosters() {
        try {
            io.execute(() -> {
                Set<String> s = new LinkedHashSet<>();
                collect(TvContract.WatchNextPrograms.CONTENT_URI, s);
                collect(TvContract.PreviewPrograms.CONTENT_URI, s);
                final List<String> list = new ArrayList<>(s);
                Collections.shuffle(list, rnd);
                h.post(() -> {
                    if (!running) return;
                    posters.addAll(list);
                    if (posters.isEmpty()) noPosters();
                    else showNext();
                });
            });
        } catch (Exception ignored) {
        }
    }

    /** 讀各 App 發布的節目海報；沒有權限或沒有節目時是空的。橫式海報優先，直式的用縮圖 */
    private void collect(Uri uri, Set<String> out) {
        try (Cursor c = getContext().getContentResolver().query(uri, null, null, null, null)) {
            while (c != null && c.moveToNext() && out.size() < MAX_POSTERS) {
                int b = c.getColumnIndex("browsable");
                if (b >= 0 && !c.isNull(b) && c.getInt(b) == 0) continue;
                String poster = str(c, "poster_art_uri"), thumb = str(c, "thumbnail_uri");
                int ar = c.getColumnIndex("poster_art_aspect_ratio");
                // 0～2 是 16:9、3:2、4:3；其餘（1:1、2:3、電影海報）當直式
                boolean portrait = ar >= 0 && !c.isNull(ar) && c.getInt(ar) > 2;
                String pick = poster == null || (portrait && thumb != null) ? thumb : poster;
                if (pick != null) out.add(pick);
            }
        } catch (Exception ignored) {
        }
    }

    private static String str(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        if (i < 0 || c.isNull(i)) return null;
        String s = c.getString(i);
        return TextUtils.isEmpty(s) ? null : s;
    }

    /** 沒有海報可放：改成大時鐘 */
    private void noPosters() {
        if (clock != null) content.removeView(clock);
        placed = false;
        buildClock(true);
    }

    private void showNext() {
        if (!running || posters.isEmpty()) return;
        final int idx = next % posters.size();
        final String uri = posters.get(idx);
        final int w = getResources().getDisplayMetrics().widthPixels;
        try {
            io.execute(() -> {
                final Bitmap b = MainActivity.decodeUri(getContext(), uri, w);
                h.post(() -> {
                    if (!running) return;
                    if (b == null) {
                        // 載不出來的（例如沒網路時的線上海報）拿掉，馬上換下一張；一張都沒有就改成時鐘
                        posters.remove(uri);
                        if (!posters.isEmpty()) h.postDelayed(this::showNext, 200);
                        else if (!shown) noPosters();
                        return;
                    }
                    shown = true;
                    next = idx + 1;
                    ImageView in = pics[1 - front];
                    final ImageView out = pics[front];
                    in.setScaleType(b.getHeight() > b.getWidth()
                            ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                    in.setImageBitmap(b);
                    in.bringToFront();
                    if (clock != null) clock.bringToFront();
                    in.animate().alpha(1f).setDuration(800).withEndAction(() -> {
                        out.setAlpha(0f);
                        out.setImageDrawable(null);
                    });
                    front = 1 - front;
                    h.postDelayed(this::showNext, SLIDE_MS);
                });
            });
        } catch (Exception ignored) {
        }
    }
}
