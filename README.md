# Quant

갤럭시 탭 S7 FE에서 토스증권 Open API로 국내·미국 주식을 모니터링하고 거래하는 안드로이드 앱입니다. 지금은 토스 연결과 설정 화면(키 등록·연결 확인·교체·삭제, 화면 켜 두기)까지 있습니다. 첫 화면은 비어 있고, 시세·보유 주식 목록, 차트, 주문은 아직 없습니다.

## 결정과 이유

| 결정 | 이유 |
| --- | --- |
| Kotlin + Jetpack Compose | 안드로이드가 공식으로 권장하는 언어와 UI 도구 |
| 앱이 토스 API를 직접 호출, 별도 서버 없음 | 태블릿 한 대에서만 쓰므로 서버가 필요 없음 |
| 태블릿(S7 FE)에서만 사용 | 다른 기기를 지원할 필요가 없음. `minSdk`·`targetSdk`는 34(안드로이드 14) |
| 가로 화면, 어두운 테마 고정 | 태블릿을 가로로 두고 쓰는 모니터링 화면 |
| 화면 켜 두기는 앱이 떠 있는 동안만, 기본값은 켜짐 | 계속 띄워 두고 보는 앱이며, 다른 앱을 쓸 때는 영향을 주지 않아야 함 |
| 토스 키는 설정 화면에서 입력하고 Keystore로 암호화해 기기에만 저장 | 저장소가 공개돼 있고 키로 주문도 할 수 있으므로 코드·커밋·APK·로그에 넣지 않음 |
| 키는 토큰 발급과 계좌 조회가 되는지 확인한 뒤 저장하고, secret은 다시 보여 주지 않음 | 틀린 키와 IP 미등록을 등록할 때 바로 구분하고, 화면으로 secret이 새지 않게 함 |
| 태블릿에는 release 빌드를 설치하고 Mac의 기본 디버그 서명 키로 서명 | debug 빌드는 USB 디버깅이 허용된 PC에서 디버거로 메모리의 secret을 읽을 수 있음. 따로 배포하지 않으므로 새 서명 비밀값은 만들지 않음 |
| 앱 데이터 전체를 클라우드 백업과 기기 이전에서 제외 | 키가 기기 밖으로 나가지 않게 함. 관심 종목도 태블릿에만 저장하기로 함 |
| 토큰은 메모리에만 두고 앱 전체가 하나를 함께 쓰며, 발급은 한 번에 하나만 진행 | 클라이언트당 토큰이 하나만 유효해 재발급하면 이전 토큰이 무효가 됨 |
| 호출 한도(429)를 넘으면 `Retry-After`와 지수 백오프 중 긴 쪽만큼 기다려 최대 3번 다시 시도 | 토스 권장 방식. 10초 넘게 기다려야 하면 기다리지 않고 오류로 알림 |
| OkHttp, kotlinx.serialization | 안드로이드에는 웹소켓 클라이언트가 없고, REST와 웹소켓을 한 라이브러리로 처리할 수 있음 |

## 빌드와 설치

JDK 17과 Android SDK(`platforms;android-37.1`, `build-tools;37.0.0`, `platform-tools`)가 필요합니다. Gradle은 wrapper가 받아 옵니다.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=$HOME/Library/Android/sdk

./gradlew assembleRelease lintDebug testDebugUnitTest
```

태블릿에서 개발자 옵션의 USB 디버깅을 켜고 연결한 뒤 설치합니다.

```sh
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/release/app-release.apk
```

APK는 Mac의 `~/.android/debug.keystore`로 서명합니다. 다른 Mac에서 빌드하거나 이 파일이 새로 만들어져 서명 키가 바뀌면 덮어 설치할 수 없으므로, 앱을 지우고 다시 설치한 뒤 토스 키를 다시 등록해야 합니다.

## 토스 키 등록

1. 토스증권 WTS의 설정 > Open API에서 `client_id`와 `client_secret`을 발급받습니다.
2. 같은 메뉴의 허용 IP 관리에 태블릿이 쓰는 네트워크의 공인 IP를 등록합니다.
3. 앱의 설정 화면에 키를 입력하고 "연결 확인 후 저장"을 누릅니다.
