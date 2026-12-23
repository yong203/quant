# Quant

갤럭시 탭 S7 FE에서 토스증권 Open API로 주식을 모니터링하고 거래하는 안드로이드 앱입니다. 지금은 화면 가운데에 "Quant"만 표시하는 빈 뼈대이며, API 호출·네트워크·주문·백그라운드 기능은 아직 없습니다.

## 결정과 이유

| 결정 | 이유 |
| --- | --- |
| Kotlin + Jetpack Compose | 안드로이드가 공식으로 권장하는 언어와 UI 도구 |
| 앱이 토스 API를 직접 호출, 별도 서버 없음 | 태블릿 한 대에서만 쓰므로 서버가 필요 없음 |
| 태블릿(S7 FE)에서만 사용 | 다른 기기를 지원할 필요가 없음. `minSdk`·`targetSdk`는 34(안드로이드 14) |

## 빌드와 설치

JDK 17과 Android SDK(`platforms;android-37.1`, `build-tools;37.0.0`, `platform-tools`)가 필요합니다. Gradle은 wrapper가 받아 옵니다.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=$HOME/Library/Android/sdk

./gradlew assembleDebug lintDebug
```

태블릿에서 개발자 옵션의 USB 디버깅을 켜고 연결한 뒤 설치합니다.

```sh
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```
