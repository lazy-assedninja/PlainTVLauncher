#!/bin/bash
# 編譯「我的電視桌面」，用 adb 安裝到 Android TV 並設為主畫面
# 用法：bash build_and_install.sh               編譯並安裝到 tv.env 裡設定的電視
#       bash build_and_install.sh --build-only  只編譯
# 電視的 IP 等本機設定放在 tv.env（不進版本控制），格式見 tv.env.example
# 所有輸出同時寫入專案資料夾裡的 build.log
# 變數後面直接接中文時寫成 ${變數}：macOS 內建的 bash 3.2 在 UTF-8 語系下，會把中文的位元組當成變數名稱的一部分
PROJECT="$(cd "$(dirname "$0")" && pwd)"   # 腳本所在的資料夾
LOG="$PROJECT/build.log"
cd "$PROJECT" || exit 1
exec > >(tee "$LOG") 2>&1
[ -f tv.env ] && . ./tv.env

echo "== 1. 偵測環境 =="
# Java 17 以上：已設定 JAVA_HOME 就沿用，否則找 Android Studio 內建的 JDK 或 java_home（macOS）
if [ -z "$JAVA_HOME" ]; then
  for c in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
           "/Applications/Android Studio.app/Contents/jre/Contents/Home"; do
    [ -z "$JAVA_HOME" ] && [ -x "$c/bin/java" ] && JAVA_HOME="$c"
  done
  [ -z "$JAVA_HOME" ] && [ -x /usr/libexec/java_home ] && JAVA_HOME=$(/usr/libexec/java_home -v 17+ 2>/dev/null)
fi
if [ -n "$JAVA_HOME" ]; then
  export JAVA_HOME; echo "JAVA_HOME=$JAVA_HOME"
else
  echo "JAVA_HOME 未設定，改用 PATH 上的 java"
fi

# Android SDK：沒有 local.properties 就依序找 ANDROID_HOME、ANDROID_SDK_ROOT 與預設安裝位置
if [ ! -f local.properties ]; then
  for s in "$ANDROID_HOME" "$ANDROID_SDK_ROOT" "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    [ -n "$s" ] && [ -d "$s/platforms" ] && { echo "sdk.dir=$s" > local.properties; break; }
  done
fi
[ -f local.properties ] || { echo "ERROR: 找不到 Android SDK，請設定 ANDROID_HOME"; exit 1; }
SDK=$(sed -n 's/^sdk\.dir=//p' local.properties)
echo "sdk.dir=$SDK"

echo "== 2. 編譯 =="
./gradlew assembleDebug --no-daemon --console=plain || { echo "ERROR: 編譯失敗（訊息在上方）"; exit 1; }
APK="$PROJECT/app/build/outputs/apk/debug/app-debug.apk"
[ -f "$APK" ] || { echo "ERROR: 找不到 APK"; exit 1; }
echo "OK: 已編譯 $APK"
[ "$1" = "--build-only" ] && exit 0

echo "== 3. 安裝到電視 =="
[ -n "$TV_IP" ] || { echo "ERROR: 請在 tv.env 設定 TV_IP（電視的 IP），格式見 tv.env.example"; exit 1; }
TV="$TV_IP"; case "$TV" in *:*) ;; *) TV="$TV:5555" ;; esac
ADB=$(command -v adb); [ -z "$ADB" ] && ADB="$SDK/platform-tools/adb"
"$ADB" connect "$TV" >/dev/null; sleep 2
S() { "$ADB" -s "$TV" shell "$@"; }
[ "$("$ADB" -s "$TV" get-state 2>/dev/null)" = "device" ] || { echo "ERROR: 連不上 ${TV}（電視是否已開啟 USB 偵錯，並允許這台電腦連線？）"; exit 1; }
"$ADB" -s "$TV" install -r "$APK" || { echo "ERROR: 安裝失敗"; exit 1; }

echo "== 4. 設為主畫面 =="
# DISABLE_LAUNCHERS：要先停用的其他桌面（空白分隔的套件名），停用後可用 pm enable 恢復
for p in $DISABLE_LAUNCHERS; do
  S pm disable-user --user 0 "$p" 2>/dev/null | grep -q disabled && echo "OK: 已停用 ${p}（恢復：adb shell pm enable ${p}）"
done
S pm set-home-activity tw.plaintv.launcher/.MainActivity
HOME_APP=$(S cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | tr -d '\r')
echo "目前主畫面：$HOME_APP"
S input keyevent KEYCODE_HOME
if echo "$HOME_APP" | grep -q tw.plaintv.launcher; then
  echo "OK: 完成！電視主畫面已換成「我的電視桌面」"
else
  echo "WARN: 主畫面還不是新桌面，若電視跳出選單請選「我的電視桌面」並按「一律」"
fi
