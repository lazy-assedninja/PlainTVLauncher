package tw.plaintv.launcher;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * 自訂顏色的對話框：上面幾個預設色，下面是色圖（左右是飽和度、上下是亮度）和色相條。
 * 遙控器操作：色相條直接用左右鍵調；色圖要先按 OK 進入調整，方向鍵改顏色，再按 OK（或返回）結束。
 * 滑鼠或觸控可以直接拖。
 */
final class ColorPicker {

    interface Done {
        void pick(int color);
    }

    private final Activity act;
    private final Overlay ov;
    private final float[] hsv = new float[3];
    /** 剛選的預設色或一開始的顏色：HSV 來回換算可能差 1，沒動過色圖就用原值 */
    private int exact;
    private boolean useExact = true;
    private View preview;
    private TextView hex;
    private SvField field;
    private HueBar hue;

    private ColorPicker(Activity act, Overlay ov, int initial) {
        this.act = act;
        this.ov = ov;
        Color.colorToHSV(initial, hsv);
        exact = initial;
    }

    /** presets 是預設色（可為空）；按「完成」呼叫 done，返回鍵呼叫 cancel（兩者都在對話框關掉之後） */
    static void show(Activity act, Overlay ov, String title, int initial, int[] presets, Done done, Runnable cancel) {
        new ColorPicker(act, ov, initial).build(title, presets, done, cancel);
    }

    private int color() {
        return useExact ? exact : Color.HSVToColor(hsv);
    }

    private void build(String title, int[] presets, final Done done, final Runnable cancel) {
        int in = ov.dp(Overlay.INSET_DP);
        final int dialogW = Math.round(ov.screenW() * 0.5f);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(in, in, in, in);

        // 標題列：色塊、標題與色碼、右上角「完成」（和外框同心）
        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        preview = new View(act);
        top.addView(preview, new LinearLayout.LayoutParams(ov.dp(Overlay.ROW_DP), ov.dp(Overlay.ROW_DP)));
        LinearLayout titles = new LinearLayout(act);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView t = ov.text(22, Overlay.TEXT, true);
        t.setText(title);
        titles.addView(t);
        hex = ov.text(13, Overlay.MUTED, false);
        titles.addView(hex);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = ov.dp(16);
        top.addView(titles, tlp);
        final TextView ok = pillButton("完成");
        top.addView(ok, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ov.dp(Overlay.ROW_DP)));
        box.addView(top);

        View first = null;
        if (presets != null && presets.length > 0) {
            TextView s = ov.text(13, Overlay.MUTED, true);
            s.setText("預設顏色");
            s.setPadding(ov.dp(4), ov.dp(22), 0, ov.dp(4));
            box.addView(s);
            // 預設色平均排滿一列；四周留邊，選到時放大和白框才不會被切掉
            int pad = ov.dp(6), n = presets.length;
            int avail = dialogW - 2 * in - 2 * pad;
            int size = Math.min(ov.dp(44), Math.round(avail / (n + (n - 1) * 0.35f)));
            int gap = n > 1 ? (avail - n * size) / (n - 1) : 0;
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(pad, pad, pad, pad);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            View match = null;
            int cur = color();
            for (final int c : presets) {
                View sw = new View(act);
                sw.setBackground(dot(c, false));
                sw.setFocusable(true);
                sw.setClickable(true);
                sw.setOnFocusChangeListener((v, has) -> {
                    v.setBackground(dot(c, has));
                    float sc = has ? 1.12f : 1f;
                    v.animate().scaleX(sc).scaleY(sc).setDuration(120).start();
                });
                sw.setOnClickListener(v -> {
                    Color.colorToHSV(c, hsv);
                    exact = c;
                    useExact = true;
                    changed();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                if (first != null) lp.leftMargin = gap;
                row.addView(sw, lp);
                if (first == null) first = sw;
                if (match == null && (c & 0xFFFFFF) == (cur & 0xFFFFFF)) match = sw;
            }
            if (match != null) first = match;   // 目前的顏色是預設色：焦點直接放在那一顆
            box.addView(row);
        }

        TextView s2 = ov.text(13, Overlay.MUTED, true);
        s2.setText("自己調：色圖按 OK 開始調整，方向鍵改顏色，再按一次 OK 結束");
        s2.setPadding(ov.dp(4), ov.dp(16), 0, ov.dp(10));
        box.addView(s2);
        field = new SvField();
        box.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ov.dp(170)));
        hue = new HueBar();
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ov.dp(30));
        hlp.topMargin = ov.dp(18);
        box.addView(hue, hlp);

        ok.setOnClickListener(v -> {
            ov.close();
            done.pick(color());
        });
        changed();
        ov.showDialog(box, dialogW, () -> {
            ov.close(false);
            cancel.run();
        });
        (first != null ? first : field).requestFocus();
    }

    private void changed() {
        int c = color();
        GradientDrawable g = ov.pill(c, ov.dp(Overlay.ROW_DP / 2f));
        g.setStroke(ov.dp(1), Overlay.veil(0x55));
        preview.setBackground(g);
        hex.setText(String.format(Locale.US, "#%06X", c & 0xFFFFFF));
        if (field != null) field.invalidate();
        if (hue != null) hue.invalidate();
    }

    private GradientDrawable dot(int c, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(c);
        g.setStroke(ov.dp(focused ? 3 : 1), focused ? Overlay.ACCENT : Overlay.veil(0x55));
        return g;
    }

    private TextView pillButton(String label) {
        final TextView b = ov.text(16, Overlay.TEXT, true);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setPadding(ov.dp(26), 0, ov.dp(26), 0);
        b.setBackground(ov.pill(Overlay.ACCENT_SOFT, ov.dp(Overlay.ROW_DP / 2f)));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnFocusChangeListener((v, has) -> {
            v.setBackground(ov.pill(has ? Overlay.ACCENT : Overlay.ACCENT_SOFT, ov.dp(Overlay.ROW_DP / 2f)));
            b.setTextColor(has ? Overlay.ON_ACCENT : Overlay.TEXT);
        });
        return b;
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /** 色圖：目前色相下，左→右飽和度 0→1，上→下亮度 1→0 */
    private final class SvField extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private boolean editing;

        SvField() {
            super(act);
            setFocusable(true);
            setClickable(true);
            setOnFocusChangeListener((v, has) -> {
                if (!has) editing = false;
                invalidate();
            });
            setOnClickListener(v -> {
                editing = !editing;
                invalidate();
            });
        }

        @Override
        protected void onDraw(Canvas c) {
            float rad = ov.dp(16);
            r.set(0, 0, getWidth(), getHeight());
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, getWidth(), 0, Color.WHITE,
                    Color.HSVToColor(new float[]{hsv[0], 1f, 1f}), Shader.TileMode.CLAMP));
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(new LinearGradient(0, 0, 0, getHeight(), 0x00000000, 0xFF000000, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            if (isFocused()) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(ov.dp(3));
                p.setColor(editing ? Overlay.ACCENT : Overlay.veil(0x99));
                r.inset(ov.dp(1.5f), ov.dp(1.5f));
                c.drawRoundRect(r, rad, rad, p);
            }
            float x = hsv[1] * getWidth(), y = (1f - hsv[2]) * getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.HSVToColor(hsv));
            c.drawCircle(x, y, ov.dp(editing ? 13 : 10), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(ov.dp(3));
            p.setColor(Color.WHITE);
            c.drawCircle(x, y, ov.dp(editing ? 13 : 10), p);
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent e) {
            if (editing) {
                float step = e.getRepeatCount() > 6 ? 0.04f : 0.02f;
                switch (keyCode) {
                    case KeyEvent.KEYCODE_DPAD_LEFT: hsv[1] = clamp(hsv[1] - step); useExact = false; changed(); return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT: hsv[1] = clamp(hsv[1] + step); useExact = false; changed(); return true;
                    case KeyEvent.KEYCODE_DPAD_UP: hsv[2] = clamp(hsv[2] + step); useExact = false; changed(); return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN: hsv[2] = clamp(hsv[2] - step); useExact = false; changed(); return true;
                    case KeyEvent.KEYCODE_BACK: return true;
                    default: break;
                }
            }
            return super.onKeyDown(keyCode, e);
        }

        @Override
        public boolean onKeyUp(int keyCode, KeyEvent e) {
            if (editing && keyCode == KeyEvent.KEYCODE_BACK) {
                editing = false;   // 返回鍵先結束調整，不關掉對話框
                invalidate();
                return true;
            }
            return super.onKeyUp(keyCode, e);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
                getParent().requestDisallowInterceptTouchEvent(true);
                hsv[1] = clamp(e.getX() / getWidth());
                hsv[2] = clamp(1f - e.getY() / getHeight());
                useExact = false;
                changed();
                return true;
            }
            return super.onTouchEvent(e);
        }
    }

    /** 色相條：左右鍵直接調 */
    private final class HueBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        HueBar() {
            super(act);
            setFocusable(true);
            setClickable(true);
            setOnFocusChangeListener((v, has) -> invalidate());
        }

        @Override
        protected void onDraw(Canvas c) {
            int[] cols = new int[7];
            for (int i = 0; i < 7; i++) cols[i] = Color.HSVToColor(new float[]{i * 60f, 1f, 1f});
            float rad = getHeight() / 2f;
            r.set(0, 0, getWidth(), getHeight());
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, getWidth(), 0, cols, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            if (isFocused()) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(ov.dp(3));
                p.setColor(Overlay.ACCENT);
                r.inset(ov.dp(1.5f), ov.dp(1.5f));
                c.drawRoundRect(r, rad, rad, p);
            }
            float x = rad + hsv[0] / 360f * (getWidth() - 2 * rad);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.HSVToColor(new float[]{hsv[0], 1f, 1f}));
            c.drawCircle(x, rad, rad - ov.dp(2), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(ov.dp(3));
            p.setColor(Color.WHITE);
            c.drawCircle(x, rad, rad - ov.dp(2), p);
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent e) {
            float step = e.getRepeatCount() > 6 ? 8f : 3f;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                hsv[0] = Math.max(0f, hsv[0] - step);
                useExact = false;
                changed();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                hsv[0] = Math.min(360f, hsv[0] + step);
                useExact = false;
                changed();
                return true;
            }
            return super.onKeyDown(keyCode, e);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
                getParent().requestDisallowInterceptTouchEvent(true);
                float rad = getHeight() / 2f;
                hsv[0] = 360f * clamp((e.getX() - rad) / (getWidth() - 2 * rad));
                useExact = false;
                changed();
                return true;
            }
            return super.onTouchEvent(e);
        }
    }
}
