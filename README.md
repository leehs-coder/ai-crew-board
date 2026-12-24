# Galaxy AI 업무 위젯

개인용 단일 계정입니다. Worker 주소와 DEVICE_KEY를 아는 기기는 동일한 Notion 데이터를 읽고 계정을 다시 연결할 수 있습니다. 키는 공유하지 마세요.

1. GitHub Settings → Secrets and variables → Actions에서 CLOUDFLARE_API_TOKEN (대상 계정 Workers 편집), CLOUDFLARE_ACCOUNT_ID를 Secrets에 저장합니다. Variables에 DEPLOY_WORKER=true를 추가하고 Actions → CI → Run workflow(main)를 실행합니다. 이후 main 푸시 시 검사 성공 후 배포합니다. 기존 ai-task-widget Worker가 있다면 먼저 wrangler.toml 이름을 변경하세요.
2. Cloudflare에서 배포된 기본 workers.dev 주소를 확인합니다. Notion public integration에 읽기 권한과 해당 주소 뒤에 /callback을 붙인 OAuth redirect URI를 등록합니다.
3. Worker Settings → Variables and Secrets에 NOTION_CLIENT_ID, NOTION_CLIENT_SECRET, DATA_SOURCE_ID (Agent Tasks 데이터 원본 ID), DEVICE_KEY (openssl rand -hex 32로 생성)를 Secret으로 저장하고 적용합니다. 초기 설정 전에는 503이 정상입니다.
4. APK 설치 후 Worker 기본 주소와 DEVICE_KEY 입력 → Notion 연결 → Agent Tasks 공유 → 앱에서 업무 새로고침 → 홈 화면 위젯 추가. 상단 원형 화살표으로 다시 조회합니다. 업무명은 Notion으로, 하단은 설정으로 이동합니다.
5. 기기 삭제 버튼은 로컬 설정과 캐시만 지웁니다. 서버 접근 차단은 DEVICE_KEY 교체 및 Notion 연결 취소로 처리합니다. OAuth 토큰은 Worker Durable Object에, 연결 키와 캐시는 Android 앱 전용 저장소에 보관합니다.

담당 AI 선택지에서 Gemini를 제외하고 한 명당 한 줄을 표시합니다. 진행중 → 검토 대기 → 실행 대기 순으로 대표 업무를 선택하고 동일 상태가 여러 건이면 건수를 표시합니다. 목록은 위아래로 스크롤합니다. 실패 시 마지막 성공본을 유지합니다.

Node 22에서 npm test, Android 폴더에서 JDK 17 및 SDK 35로 ./gradlew testDebugUnitTest lintDebug assembleDebug 실행. CI APK는 디버그 서명이 빌드마다 달라질 수 있습니다.
