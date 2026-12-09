package tw.plaintv.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/**
 * 疊在首頁上的面板：從右側滑出的面板（設定、App 選單），以及置中的對話框。
 * 直接畫在首頁的根 FrameLayout 上、不用系統 Dialog，樣式才能和首頁一致。
 * 面板打開時首頁的焦點被擋住，方向鍵只會在面板裡移動；返回鍵回上一頁或關閉。
 */
final class Overlay {

    // 中性色，不帶色相：暗色是深灰底、白字；亮色是淺灰底、深色字（setLight 切換）
    static int PANEL_BG, TEXT, MUTED, FOCUS_FILL;
    /** 強調色（圖示、對話框的聚焦框與聚焦的按鈕）；ON_ACCENT 是放在它上面的字 */
    static int ACCENT, ON_ACCENT, ACCENT_SOFT;
    static final int SCRIM = 0x99000000;
    /** 會改到首頁樣子的頁（preview）遮罩調淡，首頁的變化看得清楚 */
    private static final int SCRIM_ALPHA = SCRIM >>> 24, SCRIM_LIGHT = 0x33;
    private static boolean light;
    /** 面板打開時從右邊滑進來（外觀設定的「選單滑入」） */
    static boolean slideIn = true;

    static {
        setLight(false);
    }

    static void setLight(boolean on) {
        light = on;
        PANEL_BG = on ? 0xFFF1F2F4 : 0xFF1E1F22;
        TEXT = on ? 0xFF1C1C1E : 0xFFFFFFFF;
        MUTED = on ? 0xFF5F6368 : 0xFFA0A4AA;
        FOCUS_FILL = on ? 0xFFD6D9DE : 0xFF484B51;
        ACCENT = on ? 0xFF1C1C1E : 0xFFFFFFFF;
        ON_ACCENT = on ? 0xFFFFFFFF : 0xFF111214;
        ACCENT_SOFT = veil(0x1F);
    }

    /**
     * 主題把環境陰影的透明度調到 1（Android 9 以上，首頁的「導覽光暈」用焦點色的環境陰影做），
     * 一般的陰影要把顏色調淡，才會和原本（0.039）一樣
     */
    static void plainShadow(View v) {
        if (Build.VERSION.SDK_INT >= 28) v.setOutlineAmbientShadowColor(0x0A000000);
    }

    /** 面板上的淡色層：暗色時是半透明白，亮色時是半透明黑 */
    static int veil(int alpha) {
        return (alpha << 24) | (light ? 0x000000 : 0xFFFFFF);
    }

    // 列高與內縮：外框圓角＝聚焦列膠囊的圓角（列高的一半）＋膠囊到外框的距離，
    // 兩層弧線才會平行（同心圓角，和首頁的常用列、小工具列同一個規則）
    static final int ROW_DP = 52, INSET_DP = 26;
    static final int RADIUS_DP = ROW_DP / 2 + INSET_DP;

    /** 列尾的小圖：沒有、「›」（進下一頁）、「↗」（開到別的地方） */
    static final int T_NONE = 0, T_MORE = 1, T_EXTERNAL = 2;

    /** 關閉時原本有焦點的元件已被重畫掉，改用 tag 找回來 */
    interface FocusFallback {
        boolean focus(String tag);
    }

    private static final class Item {
        final boolean section;
        final int icon, trailing;
        final String label, value;
        final Runnable action;
        String sub;          // 標題下面的小字說明
        Boolean toggle;      // 不是 null 時，列尾畫開關
        int swatch;          // 不是 0 時，值的左邊畫一個色塊

        Item(boolean section, int icon, String label, String value, int trailing, Runnable action) {
            this.section = section;
            this.icon = icon;
            this.label = label;
            this.value = value;
            this.trailing = trailing;
            this.action = action;
        }
    }

    /** 面板的一頁：標題（可省略）、App 標頭（可省略）、分段標題與一列一列的選項。 */
    static final class Page {
        final String title;
        Bitmap headIcon;
        String headTitle, headSub;
        final List<Item> items = new ArrayList<>();
        int focus = -1;   // 回到這一頁時要聚焦第幾列
        int scrollY;   // 回到這一頁時捲到哪裡
        Supplier<Page> rebuild;   // 值變了（或從下一頁回來）時用它重畫這一頁
        boolean preview;   // 這一頁和它下面的頁會改到首頁的樣子：遮罩調淡
        Runnable onBack;   // 返回鍵先交給它（例如有還沒存的內容要先確認）；要真的回上一頁時呼叫 pop()

        Page preview() {
            preview = true;
            return this;
        }

        Page onBack(Runnable r) {
            onBack = r;
            return this;
        }

        Page(String title) {
            this.title = title;
        }

        Page header(Bitmap icon, String title, String sub) {
            headIcon = icon;
            headTitle = title;
            headSub = sub;
            return this;
        }

        Page section(String name) {
            items.add(new Item(true, 0, name, null, T_NONE, null));
            return this;
        }

        Page row(int icon, String label, String value, int trailing, Runnable action) {
            items.add(new Item(false, icon, label, value, trailing, action));
            return this;
        }

        Page radio(String label, boolean on, Runnable action) {
            return row(on ? R.drawable.ic_radio_on : R.drawable.ic_radio_off, label, null, T_NONE, action);
        }

        /** 開關列：按 OK 切換，action 自己存設定並重畫這一頁 */
        Page toggle(int icon, String label, boolean on, Runnable action) {
            row(icon, label, null, T_NONE, action);
            items.get(items.size() - 1).toggle = on;
            return this;
        }

        /** 幫上一列加一行小字說明 */
        Page sub(String text) {
            items.get(items.size() - 1).sub = text;
            return this;
        }

        /** 幫上一列的值加一個色塊（例如自訂顏色） */
        Page swatch(int color) {
            items.get(items.size() - 1).swatch = color;
            return this;
        }
    }

    private final Activity act;
    private final FrameLayout root;
    private final ViewGroup home;
    private final FocusFallback fallback;
    private final ArrayDeque<Page> stack = new ArrayDeque<>();

    private FrameLayout layer, panel;
    private LinearLayout list;
    private ScrollView listScroll;
    /** renderTop 排好版、畫出來之前要做的捲動；換頁或重畫時換成新的 */
    private ViewTreeObserver.OnPreDrawListener scrollRestore;
    private Runnable dialogBack, dialogGone;
    /** 換頁動畫；跑的時候舊的一頁還留在面板上，結束後拿掉 */
    private ValueAnimator pageAnim, scrimAnim;
    private ColorDrawable scrim;
    private View prevFocus;
    private String prevTag;
    private int homeFocusMode;

    Overlay(Activity act, FrameLayout root, ViewGroup home, FocusFallback fallback) {
        this.act = act;
        this.root = root;
        this.home = home;
        this.fallback = fallback;
    }

    boolean isShowing() {
        return layer != null;
    }

    /** 右側面板開著（不是對話框） */
    boolean isPanel() {
        return layer != null && list != null;
    }

    // ---------- 右側面板 ----------

    void showPage(Page p) {
        close(false);
        open();
        int w = Math.round(screenW() * 0.45f);
        FrameLayout panel = new FrameLayout(act);
        panel.setBackground(panelBg());
        panel.setClickable(true);   // 點面板空白處不要關掉面板
        panel.setFocusable(false);   // 可以點的元件預設也能聚焦，方向鍵不要停在面板本身
        panel.setClipToOutline(true);   // 換頁時滑動的內容切在圓角裡面
        this.panel = panel;
        newList();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                w, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        lp.setMargins(0, dp(26), dp(26), dp(26));
        layer.addView(panel, lp);
        stack.push(p);
        renderTop();
        if (slideIn) {
            panel.setTranslationX(w + dp(26));
            panel.animate().translationX(0).setDuration(SLIDE_MS).start();
            scrim.setAlpha(0);
        }
        updateScrim(slideIn ? SLIDE_MS : 0);
    }

    /** 記下目前面板的每一頁和聚焦的列（面板換成對話框之前用，例如色盤） */
    Deque<Page> snapshot() {
        Page top = stack.peek();
        if (top != null) remember(top);
        return new ArrayDeque<>(stack);
    }

    /** 重新打開面板，回到 snapshot 記下的頁和列；每一頁用 rebuild 重畫成最新的值 */
    void reopen(Deque<Page> saved) {
        Iterator<Page> it = saved.descendingIterator();   // 從最底下那一頁開始
        boolean first = true;
        while (it.hasNext()) {
            Page old = it.next();
            Page p = old.rebuild != null ? of(old.rebuild) : old;
            p.focus = old.focus;
            p.scrollY = old.scrollY;
            if (first) {
                showPage(p);
                first = false;
            } else {
                stack.push(p);
            }
        }
        renderTop();
        updateScrim(slideIn ? SLIDE_MS : 0);
    }

    /** 亮暗切換後：換掉面板底色、重畫目前這一頁 */
    void restyle() {
        if (panel == null) return;
        panel.setBackground(panelBg());
        if (list != null) refresh();
    }

    /** 用 builder 做出來的頁：值變了可以 refresh()，從下一頁回來也會重畫成最新的值 */
    static Page of(Supplier<Page> builder) {
        Page p = builder.get();
        p.rebuild = builder;
        return p;
    }

    /** 重畫目前這一頁（設定值變了），保留聚焦的位置 */
    void refresh() {
        Page top = stack.peek();
        if (top == null || top.rebuild == null || list == null) return;
        replaceTop(of(top.rebuild));
    }

    /** 進下一頁（新的一頁從右邊推進來）；返回鍵會回到這一頁原本的捲動位置和聚焦的那一列。 */
    void push(Page p) {
        push(p, true);
    }

    /** 進下一頁但不播換頁動畫（重新打開面板、直接疊回某一頁時用） */
    void pushNow(Page p) {
        push(p, false);
    }

    private void push(Page p, boolean animate) {
        Page top = stack.peek();
        if (top != null) remember(top);
        stack.push(p);
        if (animate) {
            turn(true);
        } else {
            renderTop();
            updateScrim(0);
        }
    }

    /** 換掉目前這一頁（例如值變了要重畫），保留捲動位置和聚焦的列。 */
    void replaceTop(Page p) {
        Page old = stack.poll();
        if (old != null) remember(p);
        else p.focus = -1;
        stack.push(p);
        renderTop();
    }

    // ---------- 置中對話框 ----------

    /** content 由呼叫端畫好；onBack 為 null 時返回鍵直接關閉。 */
    void showDialog(View content, int width, Runnable onBack) {
        close(false);
        open();
        FrameLayout panel = new FrameLayout(act);
        panel.setBackground(panelBg());
        panel.setClickable(true);
        panel.setFocusable(false);
        panel.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        this.panel = panel;
        layer.addView(panel, new FrameLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        dialogBack = onBack;
    }

    // ---------- 返回與關閉 ----------

    void back() {
        if (layer == null) return;
        if (list == null) {
            if (dialogBack != null) dialogBack.run();
            else close(true);
            return;
        }
        Page cur = stack.peek();
        if (cur != null && cur.onBack != null) {
            cur.onBack.run();
            return;
        }
        pop();
    }

    /** 回上一頁（不經過這一頁的 onBack）；已經是第一頁就關閉面板 */
    void pop() {
        pop(-1);
    }

    /** 同 pop()；focus ≥ 0 時選到上一頁的第 focus 列（不算分段標題），例如剛新增的那一列 */
    void pop(int focus) {
        if (layer == null || list == null) return;
        if (stack.size() > 1) {
            stack.pop();
            Page top = stack.peek();
            if (top != null && focus >= 0) top.focus = focus;
            if (top != null && top.rebuild != null) {
                Page np = of(top.rebuild);
                np.focus = top.focus;
                np.scrollY = top.scrollY;
                stack.pop();
                stack.push(np);
            }
            turn(false);
        } else {
            close(true);
        }
    }

    void close() {
        close(true);
    }

    /**
     * restore=true 時把焦點還給打開前的元件。
     * 使用者關掉右側面板（restore=true）且開著「面板從右側滑入」時，面板往右滑出、遮罩淡出：
     * 狀態馬上清掉（焦點回到首頁、可以馬上再打開），畫面上的這一層等動畫跑完才拿掉。
     */
    void close(boolean restore) {
        if (layer == null) return;
        endTurn();
        Runnable gone = dialogGone;
        dialogGone = null;
        final FrameLayout oldLayer = layer;
        final FrameLayout oldPanel = panel;
        final ColorDrawable oldScrim = scrim;
        boolean slideOut = restore && slideIn && list != null && oldPanel != null && oldPanel.getWidth() > 0
                && oldScrim != null && ValueAnimator.areAnimatorsEnabled();
        if (scrimAnim != null) scrimAnim.cancel();
        scrimAnim = null;
        scrim = null;
        if (slideOut) {
            // 舊面板的列不再跟著焦點換底色，聚焦的膠囊留著一起滑出去
            for (int i = 0; i < list.getChildCount(); i++) list.getChildAt(i).setOnFocusChangeListener(null);
            oldLayer.setOnClickListener(null);
            oldLayer.setClickable(false);
        } else {
            root.removeView(oldLayer);
        }
        layer = null;
        panel = null;
        list = null;
        listScroll = null;
        dialogBack = null;
        stack.clear();
        home.setDescendantFocusability(homeFocusMode);
        if (restore) {
            boolean ok = prevFocus != null && prevFocus.isAttachedToWindow() && prevFocus.isShown()
                    && prevFocus.requestFocus();
            if (!ok && prevTag != null) fallback.focus(prevTag);
        }
        prevFocus = null;
        prevTag = null;
        if (slideOut) {
            oldLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            slideOut(oldLayer, oldPanel, oldScrim);
        }
        if (gone != null) gone.run();
    }

    private static final int SLIDE_MS = 200;
    private static final PathInterpolator EXIT_EASE = new PathInterpolator(0.3f, 0f, 1f, 1f);

    private void slideOut(final FrameLayout oldLayer, final FrameLayout oldPanel, final ColorDrawable oldScrim) {
        oldPanel.animate().cancel();
        final float x0 = oldPanel.getTranslationX(), x1 = oldPanel.getWidth() + dp(26);
        final int a0 = oldScrim.getAlpha();
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(SLIDE_MS);
        a.setInterpolator(EXIT_EASE);
        a.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            oldPanel.setTranslationX(x0 + (x1 - x0) * f);
            oldScrim.setAlpha(Math.round(a0 * (1 - f)));
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                root.removeView(oldLayer);
            }
        });
        a.start();
    }

    /** 遮罩換成目前這一頁要的深淺（ms 是 0 時直接換） */
    private void updateScrim(long ms) {
        if (scrim == null) return;
        if (scrimAnim != null) scrimAnim.cancel();
        scrimAnim = null;
        boolean light = false;
        if (list != null) for (Page q : stack) light |= q.preview;
        int from = scrim.getAlpha(), to = light ? SCRIM_LIGHT : SCRIM_ALPHA;
        if (from == to) return;
        if (ms <= 0 || !ValueAnimator.areAnimatorsEnabled()) {
            scrim.setAlpha(to);
            return;
        }
        final ColorDrawable d = scrim;
        ValueAnimator a = ValueAnimator.ofInt(from, to);
        a.setDuration(ms);
        a.addUpdateListener(v -> d.setAlpha((Integer) v.getAnimatedValue()));
        scrimAnim = a;
        a.start();
    }

    /** 目前的對話框不論怎麼關掉（返回、按 HOME、被其他畫面取代）都會呼叫一次；在 showDialog 之後設定 */
    void onDialogGone(Runnable r) {
        dialogGone = r;
    }

    private void open() {
        prevFocus = act.getCurrentFocus();
        prevTag = prevFocus != null && prevFocus.getTag() instanceof String ? (String) prevFocus.getTag() : null;
        homeFocusMode = home.getDescendantFocusability();
        home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        layer = new FrameLayout(act);
        scrim = new ColorDrawable(0xFF000000);
        scrim.setAlpha(SCRIM_ALPHA);
        layer.setBackground(scrim);
        layer.setClickable(true);
        layer.setOnClickListener(v -> close(true));   // 用滑鼠點面板外面 = 關閉
        layer.setFocusable(false);
        root.addView(layer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ---------- 換頁 ----------

    /** 面板裡放一頁內容的捲動容器；換頁時新的一頁用新的容器，舊的滑出去後才拿掉 */
    private void newList() {
        listScroll = new ScrollView(act);
        listScroll.setVerticalScrollBarEnabled(false);
        listScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        listScroll.setClipToPadding(false);
        // 上下還有選項時，邊緣的內容淡出，看得出可以往上、往下捲
        listScroll.setVerticalFadingEdgeEnabled(true);
        listScroll.setFadingEdgeLength(dp(56));
        list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setClipToPadding(false);
        // 每列上下各有 2dp 間距，第一列和最後一列離外框剛好 INSET_DP
        list.setPadding(dp(INSET_DP), dp(INSET_DP - 2), dp(INSET_DP), dp(INSET_DP - 2));
        listScroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(listScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static final int TURN_MS = 300;
    /** 換頁的位移（面板寬的比例）與淡出、淡入的時段（動畫進度的比例） */
    private static final float TURN_SHIFT = 0.3f, OUT_END = 0.3f, IN_START = 0.2f, IN_END = 0.7f;
    private static final PathInterpolator TURN_EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    /**
     * 換到 stack 最上面那一頁：forward 是進下一頁（新的一頁從右邊滑進來、舊的往左滑出），
     * 否則是回上一頁（方向相反）。舊的一頁先淡出、新的一頁接著淡入，兩頁的字不會疊在一起。
     * 動畫跟著系統的「動畫影響時間」，電視把動畫關掉時直接換頁。
     */
    private void turn(boolean forward) {
        endTurn();
        final ScrollView oldScroll = listScroll;
        LinearLayout oldList = list;
        float w = panel != null ? panel.getWidth() : 0;
        if (oldScroll == null || w <= 0 || !ValueAnimator.areAnimatorsEnabled()) {
            renderTop();
            updateScrim(0);
            return;
        }
        // 舊頁的列不再跟著焦點換底色，聚焦的膠囊留著一起滑出去
        for (int i = 0; i < oldList.getChildCount(); i++) oldList.getChildAt(i).setOnFocusChangeListener(null);
        newList();
        renderTop();
        // 滑出去的那一頁整個不能聚焦（ScrollView 本身預設可以聚焦，只擋子元件的話，動畫中按方向鍵會跑到它身上）
        oldScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        oldScroll.setFocusable(false);
        final ScrollView newScroll = listScroll;
        final float shift = w * TURN_SHIFT * (forward ? 1 : -1);
        newScroll.setTranslationX(shift);
        newScroll.setAlpha(0f);
        oldScroll.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        newScroll.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(TURN_MS);
        a.addUpdateListener(v -> {
            float f = v.getAnimatedFraction();
            float t = TURN_EASE.getInterpolation(f);
            oldScroll.setTranslationX(-shift * t);
            newScroll.setTranslationX(shift * (1 - t));
            oldScroll.setAlpha(1 - span(f, 0f, OUT_END));
            newScroll.setAlpha(span(f, IN_START, IN_END));
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (pageAnim == animation) pageAnim = null;
                ViewGroup parent = (ViewGroup) oldScroll.getParent();
                if (parent != null) parent.removeView(oldScroll);
                newScroll.setTranslationX(0);
                newScroll.setAlpha(1f);
                newScroll.setLayerType(View.LAYER_TYPE_NONE, null);
            }
        });
        pageAnim = a;
        a.start();
        updateScrim(TURN_MS);
    }

    /** 換頁動畫還在跑時（連按、關閉面板）直接跳到結束 */
    private void endTurn() {
        if (pageAnim != null) pageAnim.end();
    }

    /** f 在 [from, to] 之間時從 0 漸變到 1 */
    private static float span(float f, float from, float to) {
        return Math.max(0f, Math.min(1f, (f - from) / (to - from)));
    }

    // ---------- 畫一頁 ----------

    private void renderTop() {
        Page p = stack.peek();
        if (p == null || list == null) return;
        list.removeAllViews();
        if (p.title != null) {
            String path = parentPath();
            if (path != null) {
                TextView b = text(13, MUTED, false);
                b.setText(path);
                b.setGravity(Gravity.CENTER);
                b.setSingleLine(true);
                b.setEllipsize(TextUtils.TruncateAt.START);   // 太長時留下靠近這一頁的那幾層
                list.addView(b, matchWrap());
            }
            TextView t = text(21, TEXT, true);
            t.setText(p.title);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, 0, 0, dp(12));
            list.addView(t, matchWrap());
        }
        if (p.headTitle != null) list.addView(appHeader(p), matchWrap());
        View first = null, target = null;
        int idx = 0;
        for (Item it : p.items) {
            if (it.section) {
                TextView s = text(13, MUTED, true);
                s.setText(it.label);
                s.setLetterSpacing(0.06f);
                s.setPadding(dp(8), dp(16), 0, dp(6));
                list.addView(s, matchWrap());
                continue;
            }
            View r = rowView(it, idx);
            if (first == null) first = r;
            if (idx == p.focus) target = r;
            idx++;
        }
        View f = target != null ? target : first;
        if (f != null) f.requestFocus();
        restoreScroll(p.scrollY, f);
    }

    /** 記下目前畫面上這一頁捲到哪裡、聚焦第幾列，回到這一頁時照著還原 */
    private void remember(Page p) {
        p.focus = focusedIndex();
        p.scrollY = listScroll != null ? listScroll.getScrollY() : 0;
    }

    /**
     * 捲到 y，再確認聚焦的列 f 看得到（例如剛新增、排在畫面外的那一列）。
     * 等排好版、畫出來之前才捲：在這之前捲，會被 ScrollView 排版時自動捲到聚焦的列蓋掉；畫出來之後才捲，會先閃一下別的位置。
     */
    private void restoreScroll(final int y, final View f) {
        final ScrollView sv = listScroll;
        if (scrollRestore != null) sv.getViewTreeObserver().removeOnPreDrawListener(scrollRestore);
        scrollRestore = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                sv.getViewTreeObserver().removeOnPreDrawListener(this);
                if (scrollRestore != this) return true;   // 已經換頁或重畫了
                scrollRestore = null;
                sv.scrollTo(0, y);
                if (f != null && f.isFocused()) {
                    f.requestRectangleOnScreen(new Rect(0, 0, f.getWidth(), f.getHeight()), true);
                }
                return true;
            }
        };
        sv.getViewTreeObserver().addOnPreDrawListener(scrollRestore);
    }

    private View rowView(final Item it, int idx) {
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(18), 0, dp(18), 0);
        r.setTag(idx);
        if (it.icon != 0) {
            ImageView ic = new ImageView(act);
            ic.setImageResource(it.icon);
            ic.setImageTintList(ColorStateList.valueOf(ACCENT));
            r.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));
        }
        TextView label = text(17, TEXT, false);
        label.setText(it.label);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = it.icon != 0 ? dp(18) : 0;
        if (it.sub != null) {
            LinearLayout texts = new LinearLayout(act);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(label);
            TextView s = text(13, MUTED, false);
            s.setText(it.sub);
            texts.addView(s);
            r.addView(texts, llp);
        } else {
            r.addView(label, llp);
        }
        if (it.swatch != 0) {
            View sw = new View(act);
            GradientDrawable g = pill(it.swatch, dp(9));
            g.setStroke(dp(1), veil(0x55));
            sw.setBackground(g);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(18), dp(18));
            slp.leftMargin = dp(12);
            r.addView(sw, slp);
        }
        if (it.value != null) {
            TextView v = text(14, MUTED, false);
            v.setText(it.value);
            v.setSingleLine(true);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vlp.leftMargin = dp(12);
            r.addView(v, vlp);
        }
        if (it.toggle != null) r.addView(switchView(it.toggle), switchLp());
        if (it.trailing != T_NONE) {
            ImageView tr = new ImageView(act);
            tr.setImageResource(it.trailing == T_MORE ? R.drawable.ic_chevron_right : R.drawable.ic_open_in_new);
            tr.setImageTintList(ColorStateList.valueOf(MUTED));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(20), dp(20));
            tlp.leftMargin = dp(10);
            r.addView(tr, tlp);
        }
        r.setFocusable(true);
        r.setClickable(true);
        plainShadow(r);
        r.setOnFocusChangeListener((v, has) -> {
            v.setBackground(has ? pill(FOCUS_FILL, dp(ROW_DP / 2f)) : null);
            v.setElevation(has ? dp(6) : 0);
        });
        r.setOnClickListener(v -> {
            if (it.action != null) it.action.run();
        });
        int h = it.sub != null ? dp(ROW_DP + 16) : dp(ROW_DP);
        if (it.sub != null) {
            r.setOnFocusChangeListener((v, has) -> {
                v.setBackground(has ? pill(FOCUS_FILL, h / 2f) : null);
                v.setElevation(has ? dp(6) : 0);
            });
        }
        LinearLayout.LayoutParams lp;
        if (it.sub != null) {
            // 說明超過兩行（例如 ADB 指令）時列跟著變高，不要蓋到下一列
            r.setMinimumHeight(h);
            r.setPadding(dp(18), dp(8), dp(18), dp(8));
            lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        } else {
            lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h);
        }
        lp.topMargin = dp(2);
        lp.bottomMargin = dp(2);
        list.addView(r, lp);
        return r;
    }

    /** 開關：開是白色軌道、深色圓點靠右；關是半透明軌道、灰色圓點靠左 */
    private View switchView(boolean on) {
        FrameLayout track = new FrameLayout(act);
        track.setBackground(pill(on ? ACCENT : veil(0x40), dp(12)));
        View knob = new View(act);
        GradientDrawable k = new GradientDrawable();
        k.setShape(GradientDrawable.OVAL);
        k.setColor(on ? ON_ACCENT : MUTED);
        knob.setBackground(k);
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(dp(18), dp(18),
                Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START));
        klp.setMargins(dp(3), 0, dp(3), 0);
        track.addView(knob, klp);
        return track;
    }

    private LinearLayout.LayoutParams switchLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(24));
        lp.leftMargin = dp(12);
        return lp;
    }

    /** App 選單上方：卡片圖、App 名稱、版本，右邊一顆關閉鈕。 */
    private View appHeader(Page p) {
        LinearLayout h = new LinearLayout(act);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, dp(2), 0, dp(8));   // 卡片圖和關閉鈕離外框都是 INSET_DP
        if (p.headIcon != null) {
            ImageView iv = new ImageView(act);
            iv.setImageBitmap(p.headIcon);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            iv.setBackground(pill(veil(0x22), dp(RADIUS_DP - INSET_DP)));   // 在左上角，圓角要和外框同心
            iv.setClipToOutline(true);
            h.addView(iv, new LinearLayout.LayoutParams(dp(96), dp(54)));
        }
        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(22, TEXT, true);
        t.setText(p.headTitle);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(t);
        if (p.headSub != null) {
            TextView s = text(13, MUTED, false);
            s.setText(p.headSub);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(s);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(18);
        h.addView(texts, tlp);

        ImageView x = new ImageView(act);
        x.setImageResource(R.drawable.ic_close);
        x.setImageTintList(ColorStateList.valueOf(TEXT));
        x.setPadding(dp(14), dp(14), dp(14), dp(14));
        x.setContentDescription("關閉");
        x.setFocusable(true);
        x.setClickable(true);
        x.setOnFocusChangeListener((v, has) -> v.setBackground(has ? pill(FOCUS_FILL, dp(ROW_DP / 2f)) : null));
        x.setOnClickListener(v -> close(true));
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(dp(ROW_DP), dp(ROW_DP));
        xlp.leftMargin = dp(12);
        h.addView(x, xlp);
        return h;
    }

    /**
     * 這一頁上面幾層的名稱，例如「首頁版面 › 串流影音」；往下找到沒有標題的頁（設定第一層）就停。
     * App 選單沒有標題，用 App 名稱。第一層下面那一頁回傳 null。
     */
    private String parentPath() {
        List<String> names = new ArrayList<>();
        Iterator<Page> it = stack.iterator();
        if (it.hasNext()) it.next();   // 跳過這一頁
        while (it.hasNext()) {
            Page q = it.next();
            String n = q.title != null ? q.title : q.headTitle;
            if (n == null) break;
            names.add(0, n);
        }
        return names.isEmpty() ? null : TextUtils.join(" › ", names);
    }

    // ---------- 小工具 ----------

    private int focusedIndex() {
        View f = act.getCurrentFocus();
        return f != null && f.getTag() instanceof Integer ? (Integer) f.getTag() : -1;
    }

    GradientDrawable panelBg() {
        return pill(PANEL_BG, dp(RADIUS_DP));
    }

    GradientDrawable pill(int fill, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        return g;
    }

    TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(act);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                act.getResources().getDisplayMetrics()));
    }

    int screenW() {
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        return Math.max(dm.widthPixels, dm.heightPixels);
    }
}
