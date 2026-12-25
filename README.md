# Galaxy AI 업무 위젯

## Agent Activity (0.10.0 준비)

기존 Notion OAuth 연결에 Agent Activity 데이터베이스 읽기 권한이 필요합니다. 기존 Agent Tasks 및 한도 데이터와 별도로 여섯 고정 ID를 검증하여 조회하며, 접근 실패 시 활동은 확인 불가로 표시합니다. DB나 행을 변경하지 않습니다. 활동은 확인 시간과 상태 출처가 유효할 때만 표시되고, 단말에서 만료 시각을 다시 계산합니다. Android의 비정확한 절전 알람과 홈 런처 제한으로 화면의 만료 표시가 지연될 수 있으며, 새로 그리거나 새로고침하면 재계산합니다. 활동 조회에 실패하면 마지막 업무 스냅샷을 유지하되 활동은 확인 불가입니다.

정식 APK는 아래의 기존 서명 및 릴리스 절차를 사용합니다. 디버그 APK는 정식 앱의 업데이트용이 아닙니다.

개인용 단일 계정입니다. Worker 주소와 DEVICE_KEY를 아는 기기는 동일한 Notion 데이터를 읽고 계정을 다시 연결할 수 있습니다. 키는 공유하지 마세요.

1. GitHub Settings → Secrets and variables → Actions에서 CLOUDFLARE_API_TOKEN (대상 계정 Workers 편집), CLOUDFLARE_ACCOUNT_ID를 Secrets에 저장합니다. Variables에 DEPLOY_WORKER=true를 추가하고 Actions → CI → Run workflow(main)를 실행합니다. 이후 main에서 Worker 관련 파일이 바뀐 푸시 또는 명시적인 CI 수동 실행 시에만 검사 성공 후 배포합니다. Android만 변경하면 Worker는 배포하지 않습니다. 기존 ai-task-widget Worker가 있다면 먼저 wrangler.toml 이름을 변경하세요.
2. Cloudflare에서 배포된 기본 workers.dev 주소를 확인합니다. Notion public integration에 읽기 권한과 해당 주소 뒤에 /callback을 붙인 OAuth redirect URI를 등록합니다.
3. Worker Settings → Variables and Secrets에 NOTION_CLIENT_ID, NOTION_CLIENT_SECRET, DATA_SOURCE_ID (Agent Tasks 데이터 원본 ID), DEVICE_KEY (openssl rand -hex 32로 생성)를 Secret으로 저장하고 적용합니다. 초기 설정 전에는 503이 정상입니다.
4. APK 설치 후 Worker 기본 주소와 DEVICE_KEY 입력 → Notion 연결 → Agent Tasks 공유 → 앱에서 업무 새로고침 → 홈 화면 위젯 추가. 상단 원형 화살표으로 다시 조회합니다. 업무명은 Notion으로, 하단은 설정으로 이동합니다.
5. 기기 삭제 버튼은 로컬 설정과 캐시만 지웁니다. 서버 접근 차단은 DEVICE_KEY 교체 및 Notion 연결 취소로 처리합니다. OAuth 토큰은 Worker Durable Object에, 연결 키와 캐시는 Android 앱 전용 저장소에 보관합니다.

담당 AI 선택지에서 Gemini를 제외하고 한 명당 한 줄을 표시합니다. 진행중 → 검토 대기 → 실행 대기 순으로 대표 업무를 선택하고 동일 상태가 여러 건이면 건수를 표시합니다. 목록은 위아래로 스크롤합니다. 실패 시 마지막 성공본을 유지합니다.

Node 22에서 npm test, Android 폴더에서 JDK 17 및 SDK 35로 ./gradlew testDebugUnitTest lintDebug assembleDebug 실행. CI APK는 디버그 서명이 빌드마다 달라질 수 있습니다.

## 정식 APK 자동 업데이트

- **한 번만 최초 설치:** [GitHub Releases](https://github.com/leehs-coder/ai-crew-board/releases/latest)의 `ai-crew-board.apk`를 설치하세요. 기존 CI 디버그 APK와 정식 서명키가 다르면 이전 앱을 삭제하고 정식 APK를 새로 설치해야 합니다. 삭제하면 로컬 Worker 주소/연결 키·위젯도 지워지므로 먼저 본인이 안전하게 보관하고 다시 연결하세요. 이후 같은 정식 키로 빌드하면 앱 데이터와 설정을 유지한 채 업데이트할 수 있습니다.
- 앱을 열면 새 정식 버전을 자동 확인·다운로드합니다. 기기에서도 OS가 허용하는 시점에 약 6시간 간격으로 확인하며, 알림 권한을 허용하면 준비된 버전을 알립니다. 앱 화면의 '앱 업데이트 확인'으로 즉시 확인할 수도 있습니다. 절전 모드·강제 종료·네트워크 상태에 따라 백그라운드 확인은 지연될 수 있습니다.
- APK는 고정된 공개 GitHub 저장소에서만 받고 다운로드 크기, SHA-256, 패키지 ID, 증가한 versionCode, 정식 버전명 및 현재 설치본과 동일한 서명 인증서를 검사합니다. 신규 버전은 Android의 일반 설치 확인 화면을 통과해야 적용됩니다. 첫 설치 시 이 앱의 '출처를 알 수 없는 앱 설치 허용' 권한을 켜야 할 수 있습니다. **무인 자동 설치는 하지 않습니다.**

### 관리자가 정식 버전 배포하기

1. 최초 한 번 별도로 PKCS12 서명키를 생성합니다. 예: `keytool -genkeypair -storetype PKCS12 -keystore ai-crew-board-release.p12 -alias ai-crew-board -keyalg RSA -keysize 3072 -validity 36500 -dname "CN=AI Crew Board"`. 강력한 암호를 사용하고 원본 키 파일/암호를 안전하게 백업합니다. 키를 잃으면 기존 설치 APK를 같은 서명으로 업데이트할 수 없습니다.
2. GitHub Settings → Secrets and variables → Actions 에 `ANDROID_RELEASE_KEYSTORE_BASE64` (PKCS12 파일 전체 base64 한 줄), `ANDROID_RELEASE_KEY_PASSWORD` (동일한 키/저장소 암호) 두 Repository secret을 등록합니다. 키·암호·base64 원문은 코드나 커밋, 로그, 채팅에 저장하지 않습니다. 배포마다 같은 키를 사용합니다.
3. 매 빌드에서 `android/app/build.gradle.kts`의 versionCode를 반드시 증가시키고 versionName을 변경합니다. main의 검증된 커밋에 대응하는 태그(예: `v0.8.0`)를 push하면 Android release workflow가 테스트, 안정 서명 APK 빌드, 서명 확인, 자동 업데이트 manifest 생성 후 Releases에 공개합니다. 태그는 APK versionName과 정확히 일치해야 합니다. CLI 없이 배포할 경우 GitHub Actions → Android release → Run workflow → main 선택 → version 입력(예: v0.8.0). 검증 후 빌드한 main 커밋에 동일 태그를 생성하며, 태그가 다른 커밋을 가리키면 실패합니다. 서명 Secrets 누락 시 배포가 실패합니다. 이 workflow는 Cloudflare Worker를 배포하지 않습니다.
4. 공개 Releases 페이지에서 APK와 `ai-crew-board-update.json`이 모두 게시됐는지 확인합니다. 첫 0.8.0 설치 후 다음 버전부터 자동 업데이트 경로를 실제 휴대폰에서 검증하세요. 일반 CI의 debug artifact 대신 정식 APK만 사용하세요.
