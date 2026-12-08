# SiteBlocker

루트 없이 동작하는 Android 사이트 차단 앱입니다. 목록에 넣은 도메인은 모든 브라우저와 앱에서 열리지 않습니다.

*A root-free Android website blocker that filters DNS locally through `VpnService`. No traffic leaves your phone except normal DNS lookups.*

## 기능

- 도메인 추가/삭제 (URL을 붙여넣어도 도메인만 추려서 저장)
- 하위 도메인까지 차단 (`youtube.com` → `www.youtube.com`, `m.youtube.com` 포함)
- 한글 도메인(IDN) 지원
- 목록을 바꾸면 즉시 반영 (VPN을 다시 만들어 시스템 DNS 캐시를 비움)
- Android "상시 VPN" 설정 지원
- 영어 / 한국어

## 동작 원리

```
앱의 DNS 요청 ──▶ 192.0.2.1 (가짜 DNS, VPN으로 라우팅)
                        │
                 BlockerVpnService
                  ├─ 차단 목록에 있음 → NXDOMAIN 응답
                  └─ 없음 → 1.1.1.1 / 8.8.8.8 로 전달 (protect된 소켓)
```

- VPN에는 가짜 DNS 주소(192.0.2.1, 문서용 TEST-NET-1 대역) 하나만 라우팅합니다. 일반 트래픽은 VPN을 거치지 않아 속도와 배터리에 영향이 거의 없습니다.
- 외부 서버나 원격 로깅이 없습니다. 차단 목록은 기기의 SharedPreferences에만 저장됩니다.

## 알려진 한계

- **비공개 DNS**(설정 → 연결 → 비공개 DNS)에 호스트 이름을 지정하면 차단이 우회됩니다. "끄기" 또는 "자동"으로 두세요.
- 브라우저의 **보안 DNS(DoH)**에 직접 제공자를 지정한 경우에도 우회됩니다.
- Android는 VPN을 한 번에 하나만 허용하므로 다른 VPN 앱과 같이 쓸 수 없습니다.
- 자신이 설정한 차단은 자신이 끌 수 있습니다. 더 강하게 막고 싶다면 설정 → 네트워크 → VPN에서 **상시 VPN**과 **VPN 없는 연결 차단**을 켜세요.

## 빌드

요구 사항: JDK 17, Android SDK (Android Studio에 포함)

```bash
./gradlew testDebugUnitTest   # 단위 테스트
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

GitHub에 푸시하면 Actions가 APK를 빌드해 아티팩트로 올립니다. `v0.1.0` 같은 태그를 푸시하면 Release에 APK가 첨부됩니다.

## 프로젝트 구조

```
app/src/main/java/io/github/siteblocker/
├── App.kt                  # 차단 목록 초기화
├── MainActivity.kt         # VPN 권한 요청, 서비스 시작/중지
├── BlocklistStore.kt       # 차단 목록 저장소 (StateFlow + SharedPreferences)
├── dns/
│   ├── Domains.kt          # 도메인 정리, 하위 도메인 매칭
│   └── Packets.kt          # IPv4/UDP/DNS 파싱, NXDOMAIN 응답 생성
├── vpn/
│   └── BlockerVpnService.kt
└── ui/
    ├── MainScreen.kt       # Compose UI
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
