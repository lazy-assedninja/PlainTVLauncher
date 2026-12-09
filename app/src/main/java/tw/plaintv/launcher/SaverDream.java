package tw.plaintv.launcher;

import android.content.Context;
import android.service.dreams.DreamService;

/**
 * 系統螢幕保護程式：電視閒置時，在其他 App 和輸入來源上也顯示同一個畫面（Saver）。
 * Google TV 的設定沒有選螢幕保護程式的畫面，要用 ADB 指定（見 README）。
 */
public class SaverDream extends DreamService {
    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);   // 按任何鍵就結束
        setFullscreen(true);
        setContentView(new Saver(this, getSharedPreferences("launcher", Context.MODE_PRIVATE)));
    }
}
