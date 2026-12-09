package tw.plaintv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;

import io.nayuki.qrcodegen.QrCode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 用手機傳設定檔：電視在區網開一個臨時的網頁，網址帶隨機碼，只在分享畫面開著時有效。
 * 匯出：手機打開網頁下載設定檔；匯入：手機打開網頁上傳設定檔，電視收到後交給 onUpload（主執行緒）讓使用者確認。
 * 不經過任何外部伺服器。
 */
final class ShareServer {
    private static final String CHARS = "abcdefghjkmnpqrstuvwxyz23456789";

    private final Context ctx;
    private final boolean upload;
    private final Supplier<String> exportJson;
    private final Consumer<String> onUpload;
    private final Handler main = new Handler(Looper.getMainLooper());
    final String token;
    private ServerSocket server;
    private volatile boolean running;

    /** upload=false：提供下載（exportJson 在背景執行緒呼叫）；upload=true：接收上傳 */
    ShareServer(Context ctx, boolean upload, Supplier<String> exportJson, Consumer<String> onUpload) {
        this.ctx = ctx.getApplicationContext();
        this.upload = upload;
        this.exportJson = exportJson;
        this.onUpload = onUpload;
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(CHARS.charAt(r.nextInt(CHARS.length())));
        token = sb.toString();
    }

    /** 電視在區網的 IPv4 位址；沒有連網路回傳 null */
    static String lanAddress(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return null;
        Network n = cm.getActiveNetwork();
        LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
        if (lp == null) return null;
        for (LinkAddress la : lp.getLinkAddresses()) {
            InetAddress a = la.getAddress();
            if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
        }
        return null;
    }

    /** QR Code 圖：每個模組 modulePx 像素，四周留 4 個模組的白邊（掃描需要的安靜區） */
    static Bitmap qrBitmap(String text, int modulePx) {
        QrCode q = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        int border = 4, n = q.size + border * 2, w = n * modulePx;
        int[] px = new int[w * w];
        for (int y = 0; y < w; y++) {
            for (int x = 0; x < w; x++) {
                int mx = x / modulePx - border, my = y / modulePx - border;
                px[y * w + x] = q.getModule(mx, my) ? Color.BLACK : Color.WHITE;   // 超出範圍 getModule 回傳 false
            }
        }
        return Bitmap.createBitmap(px, w, w, Bitmap.Config.ARGB_8888);
    }

    /** 開始接受連線，回傳連接埠 */
    int start() throws IOException {
        server = new ServerSocket(0);
        running = true;
        Thread t = new Thread(this::loop, "share-server");
        t.setDaemon(true);
        t.start();
        return server.getLocalPort();
    }

    void stop() {
        running = false;
        try {
            if (server != null) server.close();
        } catch (IOException ignored) {
        }
    }

    private void loop() {
        while (running) {
            try (Socket s = server.accept()) {
                s.setSoTimeout(10_000);
                handle(s);
            } catch (Exception ignored) {
                // 關閉時 accept 會丟例外；單一連線出錯就換下一個
            }
        }
    }

    private void handle(Socket s) throws IOException {
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        String head = readHead(in);
        if (head == null) return;
        String[] lines = head.split("\r\n");
        String[] req = lines[0].split(" ");
        if (req.length < 2) {
            send(out, 400, "text/plain", "bad request");
            return;
        }
        String method = req[0], path = req[1];
        long len = 0;
        for (String l : lines) {
            int c = l.indexOf(':');
            if (c > 0 && l.substring(0, c).trim().equalsIgnoreCase("content-length")) {
                try {
                    len = Long.parseLong(l.substring(c + 1).trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        String base = "/" + token + "/";
        if (!path.startsWith(base)) {
            send(out, 404, "text/plain; charset=utf-8", "網址已失效，請在電視上重新打開分享畫面");
            return;
        }
        String rest = path.substring(base.length());
        if ("GET".equals(method) && rest.isEmpty()) {
            send(out, 200, "text/html; charset=utf-8", upload ? UPLOAD_PAGE : DOWNLOAD_PAGE);
        } else if (!upload && "GET".equals(method) && rest.equals("plain-tv-settings.json")) {
            String name = "plain-tv-settings-" + new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()) + ".json";
            byte[] body = exportJson.get().getBytes(StandardCharsets.UTF_8);
            write(out, 200, "application/json; charset=utf-8",
                    "Content-Disposition: attachment; filename=\"" + name + "\"\r\n", body);
        } else if (upload && "POST".equals(method) && rest.equals("upload")) {
            if (len <= 0 || len > Backup.MAX_BYTES) {
                send(out, 413, "text/plain; charset=utf-8", "檔案太大或是空的");
                return;
            }
            byte[] body = readBody(in, (int) len);
            final String json = new String(body, StandardCharsets.UTF_8);
            try {
                Backup.parse(ctx, json);   // 先檢查，不對就直接回給手機
            } catch (IllegalArgumentException e) {
                send(out, 400, "text/plain; charset=utf-8", "沒辦法匯入：" + e.getMessage());
                return;
            }
            send(out, 200, "text/plain; charset=utf-8", "已經傳到電視，請在電視上確認匯入。");
            main.post(() -> {
                if (running) onUpload.accept(json);
            });
        } else {
            send(out, 404, "text/plain; charset=utf-8", "not found");
        }
    }

    /** 讀到空行為止的標頭（最多 16KB） */
    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int last = 0, c;
        while ((c = in.read()) >= 0) {
            b.write(c);
            if (b.size() > 16 * 1024) return null;
            last = (last << 8) | c;
            if (last == 0x0D0A0D0A) return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);   // \r\n\r\n
        }
        return null;
    }

    private static byte[] readBody(InputStream in, int len) throws IOException {
        byte[] b = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(b, off, len - off);
            if (n < 0) throw new IOException("eof");
            off += n;
        }
        return b;
    }

    private static void send(OutputStream out, int code, String type, String body) throws IOException {
        write(out, code, type, "", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void write(OutputStream out, int code, String type, String extra, byte[] body) throws IOException {
        String status = code == 200 ? "OK" : code == 400 ? "Bad Request" : code == 404 ? "Not Found" : "Error";
        String h = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + extra
                + "Connection: close\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private static final String STYLE = "<meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<style>body{font-family:system-ui,-apple-system,sans-serif;background:#111;color:#eee;margin:0;"
            + "padding:40px 24px;max-width:480px}h1{font-size:24px}p{color:#aaa;line-height:1.6}"
            + ".b{display:block;box-sizing:border-box;width:100%;padding:16px;border:0;border-radius:28px;"
            + "background:#fff;color:#000;font-size:18px;text-align:center;text-decoration:none;margin-top:24px}"
            + "input{margin-top:16px;color:#eee;font-size:16px}</style>";

    private static final String DOWNLOAD_PAGE = "<!doctype html><html lang=\"zh-Hant\"><title>電視桌面設定</title>"
            + STYLE + "<h1>電視桌面設定</h1>"
            + "<p>下載這台電視的桌面設定檔。之後可以在電視的「備份與工具 › 用手機匯出／匯入 › 從手機匯入」上傳這個檔案。</p>"
            + "<a class=\"b\" href=\"plain-tv-settings.json\" download>下載設定檔</a>"
            + "<p>電視上的分享畫面關掉後，這個網址就失效了。</p></html>";

    private static final String UPLOAD_PAGE = "<!doctype html><html lang=\"zh-Hant\"><title>匯入桌面設定</title>"
            + STYLE + "<h1>匯入桌面設定</h1>"
            + "<p>選擇之前下載的設定檔（.json），上傳後在電視上確認。</p>"
            + "<input type=\"file\" id=\"f\" accept=\".json,application/json\">"
            + "<button class=\"b\" id=\"u\">上傳到電視</button><p id=\"m\"></p>"
            + "<script>document.getElementById('u').onclick=function(){"
            + "var f=document.getElementById('f').files[0],m=document.getElementById('m');"
            + "if(!f){m.textContent='請先選擇設定檔';return}"
            + "m.textContent='上傳中…';"
            + "fetch('upload',{method:'POST',body:f}).then(function(r){return r.text()})"
            + ".then(function(t){m.textContent=t},function(e){m.textContent='上傳失敗：'+e})};</script></html>";
}
