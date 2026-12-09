package tw.plaintv.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 備份與設定檔：把桌面設定（SharedPreferences）存成 JSON。
 * 備份放在 App 的外部檔案資料夾 backups/（ADB 拿得到、放得進去），解除安裝時會一起刪掉。
 * 檔名 plain-tv-日期-時間-種類.json，種類：auto（每天自動）、manual（立即備份）、before（還原或匯入前）、import（從手機匯入）。
 */
final class Backup {
    static final String K_AUTO = "bk_auto", K_LAST_AUTO = "bk_last_auto", K_KEEP = "bk_keep";
    /** 每天自動備份保留幾份（bk_keep 存的是索引） */
    static final int[] KEEP_COUNTS = {3, 7, 14, 30};
    static final String[] KEEP_NAMES = {"3 份", "7 份", "14 份", "30 份"};
    static final int KEEP_DEF = 1;
    static final int FORMAT = 1;
    private static final long DAY = 24 * 60 * 60 * 1000L;
    static final long MAX_BYTES = 1 << 20;

    /** 這台電視自己的狀態，不放進設定檔，還原時也保留原本的值 */
    private static final Set<String> LOCAL = new HashSet<>(Arrays.asList(
            "auto_boot",      // 開機次數
            "last_used",      // 最近開過的 App
            "setup_seen",     // 檢查表是否自動打開過
            "epg_asked",      // 是否要求過讀取電視節目資料的權限（匯入別台的值，第一次要求時會直接開 App 資訊）
            "tm_stop_at",     // 正在倒數的定時停止播放
            K_LAST_AUTO));

    static final String AUTO = "auto", MANUAL = "manual", BEFORE = "before", IMPORT = "import";
    private static final String[] KINDS = {AUTO, MANUAL, BEFORE, IMPORT};
    private static final String[] KIND_NAMES = {"自動", "手動", "還原前", "匯入"};
    /** 每種最多留幾份：自動的照設定，手動的不刪 */
    private static final int[] KEEP = {0, -1, 3, 3};

    private Backup() {
    }

    // ---------- JSON ----------

    static String export(Context c, SharedPreferences p) {
        try {
            JSONObject root = new JSONObject();
            root.put("app", c.getPackageName());
            root.put("format", FORMAT);
            root.put("created", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(new Date()));
            root.put("prefs", prefsJson(p));
            return root.toString(1);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject prefsJson(SharedPreferences p) throws JSONException {
        JSONObject m = new JSONObject();
        for (Map.Entry<String, ?> e : new TreeMap<>(p.getAll()).entrySet()) {
            if (LOCAL.contains(e.getKey()) || e.getValue() == null) continue;
            Object v = e.getValue();
            JSONObject o = new JSONObject();
            if (v instanceof Boolean) o.put("t", "b");
            else if (v instanceof Integer) o.put("t", "i");
            else if (v instanceof Long) o.put("t", "l");
            else if (v instanceof Float) o.put("t", "f");
            else if (v instanceof String) o.put("t", "s");
            else if (v instanceof Set) {
                o.put("t", "ss");
                List<String> l = new ArrayList<>();
                for (Object x : (Set<?>) v) l.add(String.valueOf(x));
                Collections.sort(l);
                v = new JSONArray(l);
            } else continue;
            o.put("v", v instanceof Float ? (double) (Float) v : v);
            m.put(e.getKey(), o);
        }
        return m;
    }

    /** 讀設定檔；不是本桌面的設定檔或格式不對時丟 IllegalArgumentException（訊息給使用者看） */
    static Map<String, Object> parse(Context c, String json) {
        JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (JSONException e) {
            throw new IllegalArgumentException("不是設定檔（JSON 格式不對）");
        }
        if (!c.getPackageName().equals(root.optString("app"))) {
            throw new IllegalArgumentException("不是這個桌面的設定檔");
        }
        if (root.optInt("format", 0) > FORMAT) {
            throw new IllegalArgumentException("設定檔是較新版本的桌面匯出的，請先更新桌面");
        }
        JSONObject m = root.optJSONObject("prefs");
        if (m == null) throw new IllegalArgumentException("設定檔裡沒有設定");
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            for (Iterator<String> it = m.keys(); it.hasNext(); ) {
                String k = it.next();
                if (LOCAL.contains(k)) continue;
                JSONObject o = m.getJSONObject(k);
                String t = o.getString("t");
                switch (t) {
                    case "b": out.put(k, o.getBoolean("v")); break;
                    case "i": out.put(k, o.getInt("v")); break;
                    case "l": out.put(k, o.getLong("v")); break;
                    case "f": out.put(k, (float) o.getDouble("v")); break;
                    case "s": out.put(k, o.getString("v")); break;
                    case "ss": {
                        JSONArray a = o.getJSONArray("v");
                        Set<String> s = new LinkedHashSet<>();
                        for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
                        out.put(k, s);
                        break;
                    }
                    default: break;   // 不認得的型別略過
                }
            }
        } catch (JSONException e) {
            throw new IllegalArgumentException("設定檔內容不完整");
        }
        return out;
    }

    /** 用設定檔取代目前的設定（這台電視自己的狀態保留） */
    @SuppressWarnings("unchecked")
    static void apply(SharedPreferences p, Map<String, Object> m) {
        SharedPreferences.Editor ed = p.edit();
        for (String k : p.getAll().keySet()) if (!LOCAL.contains(k)) ed.remove(k);
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Object v = e.getValue();
            String k = e.getKey();
            if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) ed.putInt(k, (Integer) v);
            else if (v instanceof Long) ed.putLong(k, (Long) v);
            else if (v instanceof Float) ed.putFloat(k, (Float) v);
            else if (v instanceof String) ed.putString(k, (String) v);
            else if (v instanceof Set) ed.putStringSet(k, (Set<String>) v);
        }
        ed.commit();   // 之後馬上重新啟動，要確定寫進去了
    }

    // ---------- 備份檔 ----------

    static File dir(Context c) {
        File d = c.getExternalFilesDir("backups");
        if (d == null) d = new File(c.getFilesDir(), "backups");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** 存一份備份，回傳檔案；同一秒存兩份時後面加序號 */
    static File save(Context c, SharedPreferences p, String kind) throws IOException {
        return write(c, p, export(c, p), kind);
    }

    static File write(Context c, SharedPreferences p, String json, String kind) throws IOException {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File d = dir(c);
        File f = new File(d, "plain-tv-" + stamp + "-" + kind + ".json");
        for (int i = 2; f.exists(); i++) f = new File(d, "plain-tv-" + stamp + "-" + kind + "-" + i + ".json");
        File tmp = new File(d, f.getName() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(json.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) throw new IOException("rename");
        prune(c, p);
        return f;
    }

    /** 資料夾裡的設定檔（含用 ADB 放進來的），新的在前 */
    static List<File> list(Context c) {
        List<File> out = new ArrayList<>();
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) if (f.isFile() && f.getName().endsWith(".json")) out.add(f);
        Collections.sort(out, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    /** 檔名看得出種類的回傳種類名稱，其他（ADB 放進來的）回傳「檔案」 */
    static String kindName(File f) {
        String k = kind(f);
        for (int i = 0; i < KINDS.length; i++) if (KINDS[i].equals(k)) return KIND_NAMES[i];
        return "檔案";
    }

    private static String kind(File f) {
        String n = f.getName();
        if (!n.startsWith("plain-tv-")) return null;
        String[] parts = n.substring(0, n.length() - ".json".length()).split("-");
        // plain-tv-日期-時間-種類[-序號]
        return parts.length >= 5 ? parts[4] : null;
    }

    private static void prune(Context c, SharedPreferences p) {
        for (int i = 0; i < KINDS.length; i++) {
            int keep = AUTO.equals(KINDS[i]) ? autoKeep(p) : KEEP[i];
            if (keep < 0) continue;
            int n = 0;
            for (File f : list(c)) {
                if (!KINDS[i].equals(kind(f))) continue;
                //noinspection ResultOfMethodCallIgnored
                if (++n > keep) f.delete();
            }
        }
    }

    static String read(File f) throws IOException {
        if (f.length() > MAX_BYTES) throw new IOException("too large");
        try (InputStream in = new FileInputStream(f)) {
            return readAll(in, MAX_BYTES);
        }
    }

    static String readAll(InputStream in, long max) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > max) throw new IOException("too large");
        }
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    // ---------- 每天自動備份 ----------

    /** 每天自動備份：預設關，要用的人自己打開 */
    static boolean autoOn(SharedPreferences p) {
        return p.getBoolean(K_AUTO, false);
    }

    /** 自動備份保留的份數；調少時，多出來的舊備份到下次存任何備份時才刪 */
    static int autoKeep(SharedPreferences p) {
        int i = p.getInt(K_KEEP, KEEP_DEF);
        return KEEP_COUNTS[i >= 0 && i < KEEP_COUNTS.length ? i : KEEP_DEF];
    }

    /** 開著「每天自動備份」且距離上次超過一天就備份；設定和最新一份備份一樣時不另存（在背景執行緒呼叫） */
    static void autoIfDue(Context c, SharedPreferences p) {
        if (!autoOn(p)) return;
        long now = System.currentTimeMillis();
        long last = p.getLong(K_LAST_AUTO, 0);
        if (last > 0 && now - last < DAY && now >= last) return;
        try {
            String cur = prefsJson(p).toString();
            List<File> all = list(c);
            boolean same = false;
            if (!all.isEmpty()) {
                try {
                    JSONObject latest = new JSONObject(read(all.get(0)));
                    JSONObject lp = latest.optJSONObject("prefs");
                    same = lp != null && cur.equals(lp.toString());
                } catch (Exception ignored) {
                }
            }
            if (!same) save(c, p, AUTO);
            p.edit().putLong(K_LAST_AUTO, now).apply();
        } catch (Exception ignored) {
        }
    }

    /** 最新一份備份的時間；沒有備份回傳 0 */
    static long latest(Context c) {
        List<File> l = list(c);
        return l.isEmpty() ? 0 : l.get(0).lastModified();
    }
}
