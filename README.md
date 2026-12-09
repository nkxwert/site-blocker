# SiteBlocker

루트 없이 동작하는 Android 사이트 차단 앱입니다. 목록에 넣은 도메인은 모든 브라우저와 앱에서 열리지 않습니다.

*A root-free Android website blocker that filters DNS locally through `VpnService`. No traffic leaves your phone except normal DNS lookups.*

## 기능

- 홈 화면 가운데 큰 버튼으로 켜기/끄기, 사이트 추가·옵션은 설정 화면에서
- 도메인 추가/삭제 (URL을 붙여넣어도 도메인만 추려서 저장)
- 하위 도메인까지 차단 (`youtube.com` → `www.youtube.com`, `m.youtube.com` 포함)
- **관련 도메인 함께 차단**: 유명 서비스는 앱 전용 도메인까지 막음 (`youtube.com` → `youtu.be`, `googlevideo.com`, `ytimg.com` …)
- **DNS 우회 막기**: 브라우저 보안 DNS(DoH) 제공자 이름과 Firefox canary 도메인에 NXDOMAIN 응답, 8.8.8.8·1.1.1.1 같은 공용 DNS 주소를 VPN으로 끌어와 53번 질의는 필터링하고 DoH/DoT TCP 연결은 즉시 RST
- 비공개 DNS가 호스트 이름 모드면 경고와 설정 바로가기
- 재부팅·앱 업데이트 후 자동으로 다시 켜짐
- **사이트별 하루 허용 시간** (설정 → 사이트별 하루 시간 제한): 평소엔 차단, "열기"를 누르면 오늘 남은 시간 동안만 열림. 시간이 끝나거나 잠그면 다시 차단, 자정에 초기화
- **길게 눌러 확인**: 차단 끄기, 사이트 열기·삭제, 허용 시간 늘리기, 차단 강화 옵션 끄기, 누르는 시간 줄이기는 버튼을 N초(기본 30초, 끄기/10초/30초/1분/2분) 동안 계속 눌러야 실행. 누르는 동안 원이 줄어들고, 손을 떼면 처음부터
- 한글 도메인(IDN) 지원
- 목록을 바꾸면 즉시 반영 (VPN을 다시 만들 때 가짜 DNS 주소를 192.0.2.1 ↔ 192.0.2.3으로 바꿔 시스템과 Chrome의 DNS 캐시를 비움. Android 11+는 같은 설정이면 캐시를 유지하기 때문)
- 큰 DNS 응답: 잘린 응답은 TCP로 다시 받아 오고, 앱이 받을 수 있는 크기로 맞춤. 그래도 큰 응답은 앱이 TCP로 다시 물으면 앱 안의 TCP DNS가 답함 (IPv4·IPv6)
- 기록: 홈 오른쪽 위 달력 아이콘 → 달력으로 날마다 몇 번 막았는지, 제한 사이트를 얼마나 썼는지 보기. 날짜를 누르면 사이트별 내역 (휴대폰에만 400일 보관)
- 내 명언: 설정 → 표시 → 내 명언에서 직접 추가·삭제, 기본 명언도 하나씩(또는 한꺼번에) 켜고 끄기
- 전체 차단 모드: 설정 → 전체 차단. 허용 목록(처음엔 카카오톡)과 Android·Google Play·삼성 필수 연결만 열고 나머지 사이트·앱 접속을 모두 막음. 끄거나 허용을 늘리는 건 꾹 누르기 필요
- 사이트 추가: 이름(유튜브, 인스타…)이나 주소를 치면 자동완성. 목록에 사이트 아이콘 표시 (Google·DuckDuckGo 아이콘 서비스에서 받아 캐시, 설정 → 표시에서 끌 수 있음)
- 버튼을 누를 때마다 "시간은 금이다" 같은 명언 표시 (길게 누르는 동안엔 8초마다 바뀜). 설정 → 표시에서 끄거나, 명언 언어(기기 설정·한국어·English)를 고를 수 있음
- 차단되면 알림으로 "youtube.com 차단됨 · SiteBlocker가 차단함"을 알려줌 (끌 수 있음)
- 최근 막은 접속과 사이트별 차단 횟수 표시
- Android "상시 VPN" 설정 지원
- 영어 / 한국어

## 동작 원리

```
앱의 DNS 요청 ──▶ 192.0.2.1 (가짜 DNS, VPN으로 라우팅)
                        │
                 BlockerVpnService
                  ├─ 차단 목록에 있음 → NXDOMAIN 응답
                  └─ 없음 → 현재 네트워크(와이파이/통신사) DNS로 전달,
                            실패하면 1.1.1.1 / 8.8.8.8 (protect된 소켓)
```

- VPN에는 가짜 DNS 주소(192.0.2.1, 문서용 TEST-NET-1 대역) 하나만 라우팅합니다. 일반 트래픽은 VPN을 거치지 않아 속도와 배터리에 영향이 거의 없습니다.
- 외부 서버나 원격 로깅이 없습니다. 차단 목록은 기기의 SharedPreferences에만 저장됩니다.

## 불법·성인 사이트 차단

설정 → 차단 강화에서 켜면 불법 웹툰·영상·토렌트 사이트와 성인 사이트를 항상 막습니다.

- 주소의 숫자만 바꿔 옮겨 다니는 사이트(`newtoki470.com` 등)는 이름 패턴으로 막습니다.
- 성인 사이트는 이름·단어·전용 도메인(.xxx 등)으로 막고, 나머지는 가족용 DNS(Cloudflare for Families, CleanBrowsing)가 걸러냅니다. 켜 있는 동안은 통신사/와이파이 DNS 대신 이 DNS를 씁니다.
- 사용 시간, 허용 목록으로 열 수 없고, DNS 우회 막기도 항상 켜집니다. 끄려면 길게 눌러야 합니다.

## VPN 예외 앱

VPN이 켜져 있으면 실행을 거부하는 은행·증권·게임 앱은 설정 → 차단 강화 → **VPN 예외 앱**에서 VPN 밖으로 뺄 수 있습니다 (`addDisallowedApplication`). 그 앱 안에서는 차단이 적용되지 않습니다.

- 브라우저, 자주 막는 앱(유튜브·인스타그램·틱톡 등), 웹페이지를 여는 앱(카카오톡·네이버 등)은 넣을 수 없습니다. VPN을 만들 때도 다시 확인합니다.
- 추가할 때는 길게 눌러야 하고, 빼는 것은 바로 됩니다.
- 시스템의 "VPN 없는 연결 차단"이 켜져 있으면 예외 앱은 인터넷을 쓸 수 없습니다 (Android 동작). 앱이 이 경우 경고를 띄웁니다.
- VPN이 켜져 있다는 사실 자체를 확인하는 앱은 예외로 넣어도 계속 막을 수 있습니다.

## 차단 알림

DNS 단계에서 막기 때문에 브라우저에는 "사이트에 연결할 수 없음" 같은 일반 오류만 보입니다. 대부분의 사이트가 HTTPS라 브라우저 안에 안내 페이지를 띄울 수 없어서, 대신 차단되는 순간 **헤드업 알림**으로 어떤 사이트를 SiteBlocker가 막았는지 알려줍니다. 한 번 페이지를 열 때 여러 DNS 요청이 나가므로 10초 안의 요청은 한 번으로 세고, 알림 팝업은 30초에 한 번까지만 띄웁니다 (그 사이에는 조용히 갱신). 화면이 꺼져 있을 때의 요청, CDN 같은 관련 도메인 요청(다른 사이트에 박힌 유튜브 영상 등), `graph.` 같은 SDK·통계 요청은 막기만 하고 세거나 알리지 않습니다. Android 13 이상에서는 알림 권한이 필요합니다.

## 시간 제한

DNS로는 브라우저에서 실제로 페이지를 보고 있는 시간을 알 수 없어서, "열어둔 시간"을 셉니다. 열기를 누르면 그날 남은 시간 동안 열리고, 일찍 잠그면 연 시간만큼만 차감됩니다. 열려 있는 동안은 남은 시간이 줄어드는 알림과 "지금 잠그기" 버튼이 표시되고, 그 사이트의 DNS 응답 TTL을 30초로 줄여 시간이 끝나면 캐시가 빨리 비워지게 합니다. 시간이 끝나면 VPN을 다시 만들어 DNS 캐시를 비우지만, 이미 열려 있던 연결(재생 중인 영상 등)은 앱이 새로 연결할 때까지 이어질 수 있습니다.

## 알려진 한계

- **비공개 DNS**(설정 → 연결 → 비공개 DNS)에 호스트 이름을 지정하면 차단이 우회됩니다. "끄기" 또는 "자동"으로 두세요.
- 브라우저의 **보안 DNS(DoH)**에 직접 제공자를 지정한 경우에도 우회됩니다.
- Android는 VPN을 한 번에 하나만 허용하므로 다른 VPN 앱과 같이 쓸 수 없습니다.
- 휴대폰 **시계를 바꾸면** 하루 사용 시간 제한이 초기화될 수 있습니다. 시간 설정은 "자동"으로 두세요.
- 자신이 설정한 차단은 자신이 끌 수 있습니다. 더 강하게 막고 싶다면 설정 → 네트워크 → VPN에서 **상시 VPN**과 **VPN 없는 연결 차단**을 켜세요.

## 빌드

요구 사항: JDK 17, Android SDK (Android Studio에 포함)

```bash
./gradlew testDebugUnitTest   # 단위 테스트
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk (약 10 MB)
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk (약 1.5 MB, 더 빠름)
```

release 빌드는 기본적으로 디버그 키로 서명됩니다. CI의 디버그 키는 빌드마다 달라서 새 APK를 업데이트로 설치할 수 없으니, 고정 키를 쓰려면:

```bash
keytool -genkeypair -v -keystore release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias siteblocker
export SITEBLOCKER_KEYSTORE=$PWD/release.jks SITEBLOCKER_KEYSTORE_PASSWORD=... SITEBLOCKER_KEY_ALIAS=siteblocker SITEBLOCKER_KEY_PASSWORD=...
./gradlew assembleRelease
```

GitHub Actions에서는 저장소 Secrets에 `KEYSTORE_BASE64`(`base64 -w0 release.jks` 결과), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`를 넣으면 됩니다. 키 파일은 절대 커밋하지 마세요.

GitHub에 푸시하면 Actions가 APK를 빌드해 아티팩트로 올립니다. `v0.1.0` 같은 태그를 푸시하면 Release에 APK가 첨부됩니다.

## 프로젝트 구조

```
app/src/main/java/io/github/siteblocker/
├── App.kt                  # 차단 목록 초기화
├── MainActivity.kt         # VPN 권한 요청, 서비스 시작/중지
├── BlocklistStore.kt       # 차단 목록·설정 저장소 (StateFlow + SharedPreferences)
├── BlockEvents.kt          # 사이트별 차단 횟수 / 마지막 차단 시각
├── Limits.kt               # 하루 허용 시간, 사용량, 길게 누르기 시간
├── BootReceiver.kt         # 재부팅·업데이트 후 자동 재시작
├── PrivateDns.kt           # 비공개 DNS(엄격 모드) 감지
├── dns/
│   ├── Domains.kt          # 도메인 정리, 하위 도메인 매칭
│   ├── Companions.kt       # 서비스별 관련 도메인
│   ├── Bypass.kt           # DoH 제공자, 공용 DNS 주소
│   └── Packets.kt          # IPv4/UDP/DNS 파싱, NXDOMAIN 응답, TCP RST 생성
├── vpn/
│   ├── BlockerVpnService.kt
│   ├── Upstreams.kt        # 전달할 DNS 서버 (현재 네트워크 우선)
│   ├── BlockNotifier.kt    # "OO 차단됨" 알림
│   └── SessionNotifier.kt  # 열어둔 사이트 카운트다운 알림
└── ui/
    ├── MainScreen.kt       # 화면 상태, 홈 ↔ 설정 전환
    ├── HomeScreen.kt       # 가운데 전원 버튼
    ├── SettingsScreen.kt   # 사이트 추가, 차단 강화 옵션, 알림
    ├── LimitsScreen.kt     # 사이트별 시간 제한, 열기/잠그기, 길게 누르기 시간
    ├── LimitComponents.kt  # 길게 누르기 대화상자, 시간 제한 선택, 허용 시간 행
    ├── Components.kt
    └── Theme.kt
```

## 기여

이슈와 PR 환영합니다. 아이디어:

- 공개 차단 목록(hosts 파일) 가져오기
- 시간대별 차단, 잠금(해제 지연) 모드
- 차단 통계
- 업스트림 DNS 선택

## 라이선스

[MIT](LICENSE)
