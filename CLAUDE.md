# CLAUDE.md — skincare-backend

스마트폰 피부 사진 + 설문 → **DenseNet121 6종 이미지 분류**(건선·아토피·여드름·정상·주사·지루, 참고 정보) → **Qwen2.5 성분·관리법 추천**을 하는 서비스의 **백엔드**다. Spring Boot 4.1 (Java 21) · JdbcClient · Flyway · PostgreSQL 16. 담당 이현승, 리뷰어 정도희.

10/16 **개정 수행계획서(2026-10-15)**를 반영했다: 회귀 지표(수분·탄력·색소침착·모공) 측정·ROI·점수·추이는 범위에서 빠졌고, 분석 API·DB·AI 연동이 분류 → 추천 2단계로 바뀌었다(호환이 깨지는 변경, 앱 DTO도 함께 갱신). 개정안은 Swift iOS 앱 → Spring Boot → FastAPI 구성을 채택했다(SC-0x 팀 문서에는 아직 React 웹·NestJS로 적혀 있음). NestJS 구현은 `archive/nestjs` 브랜치에 있고(개정 전 API) 참고만 한다.

클라이언트는 **Swift iOS 앱과 Android 앱**(11/18 추가)이다. 네이티브 앱용 리프레시 토큰 본문 전달(`X-Client: ios`·`android`, TRD §9.1)만 **[앱 협의]**로 더했다. 앱은 `Origin`을 보내지 않아 CORS와 무관하다.

10/16 이후 추가 계약(모두 기존 필드 유지): 11/12 `quality_rejected` 보류·`generation` 출처·`avoidIngredients`(V3), 11/13 Grad-CAM `disease.explanation`(V4), 11/17 `survey.symptomProfile`, 11/18 Android, 11/24 측면 사진 `survey.captureView`·`sideCaptureAvailable`, 피부 자료 검색 `POST /knowledge/search`(`knowledge/`, TRD §12.8), 성분 출처 `ingredients[].evidence`, 11/29 피부 상태 측정 `measurement`(V5)·이전 측정과 비교 `GET /analyses/{id}/trend`(skincare-docs `docs/추가기획_20261129.md` 1.4가 앱 계약, TRD §10.6·§12.9). 앱에 주는 API 전체·변경 이력은 `docs/api변경사항.md`(앱 레포 `docs/new_common/`에 사본)다. API가 바뀌면 이 문서도 함께 고친다.

## 먼저 읽을 것

- **`docs/TRD.md`가 구현 기준이다.** 기능을 만들기 전에 해당 절을 읽는다. 이 파일에는 요약과 규칙만 있다.
  - 공통 규약 §7 · DB §8 · 인증 §9 · 분석 API §10 · 분류·추천 상태 §11 · AI 연동 §12 · 추천 큐 §13 · 상태 §14 · 보안 §15 · 테스트 §16 · 배포 §17 · 단계 §18 · 앱 계약 부록 B
- 팀 원본 문서. 우선순위: **개정 수행계획서 > SC 팀 문서 > TRD > 추측**.
  - 개정 수행계획서: `skincare-ai/docs/project/09-revised-project-plan.md` (같은 폴더에 원본 docx, 브랜치 `feat/rec-sllm-v2` 커밋 `d09e597`). 부록 A가 AI 계약, 부록 B가 앱·백엔드 계약이다. 이 레포에는 두지 않는다.
  - SC-01 요구사항 ~ SC-08 테스트 계획: `skincare-ai/docs/project/`. 회귀 지표 관련 내용은 개정안이 대체한다.
- 로컬 참고용 클론 (읽기 전용으로 쓰고 이 레포에 코드를 복사하지 않는다):
  - `../AI` — skincare-ai, 최신 개발 브랜치 `fix/ai-response-flow`(`feat/rec-sllm-v2` 포함, 11/29 기준 `315d3bc`). 지식 검색 `server/knowledge.py`·`docs/skin-knowledge.md`. 측면 분류 `/infer/disease/side`는 11/29 기준 저장소에 없고 팀 AI 서버에만 있다. 작업 트리가 뒤처져 있으면 `git -C ../AI fetch` 후 `git -C ../AI show origin/fix/ai-response-flow:<경로>`로 읽는다. AI 스키마 `server/schemas.py`(`DiseasePrediction`·`DiseaseRecommendRequest`), 분류→고민 매핑 `configs/disease_mapping.yaml`, fixture 원본 `docs/fixtures/disease-pipeline/`, 실행 안내 `docs/disease-pipeline.md`
  - `../AI_FE` — skincare-frontend (iOS 앱 정도희, `Android/`). 최신 앱은 `chore/ios-project-setup`(11/27–28 PR #2·#3으로 `fix/ai-response-flow`를 합침). `develop`·`main`은 11/29 기준 README뿐이다
- 운영: `https://skincare.doi2.my` (정도희 Mac mini, Cloudflare 터널, AI는 Tailscale로 김우주 PC). develop 푸시 자동 배포는 `ci/deploy-tailscale` 브랜치(`docs/deploy.md`)에 있고 11/29 기준 develop에 머지되지 않았다 — 운영 반영은 수동 배포
- 이 레포 브랜치: `main`(배포·발표, **건드리지 않음**) ← `develop`(백엔드 개발 브랜치). 작업은 `develop`에서 하고 `develop`에 푸시한다 (10/12 이현승 결정).
- 진행 상황은 TRD §18.1 체크리스트로 관리한다. 항목을 끝내면 체크한다.

## 명령어

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)   # macOS. Java 21 필요
docker compose up -d db          # 로컬 PostgreSQL
cp .env.example .env             # AI_MODE=fixture 가 기본
./gradlew seed                   # test01~40@skincare.dev, test01에 완료 분석 25건 (마이그레이션도 적용)
./gradlew bootRun                # http://localhost:8080/api/docs (기동 시 Flyway 마이그레이션)

./gradlew spotlessApply          # 형식 맞추기 (CI는 spotlessCheck)
./gradlew test                   # 단위 (DB 없음)
./gradlew integrationTest        # 통합 (PostgreSQL, <DB이름>_test 자동 생성), AI_MODE=fixture
./gradlew bootJar                # build/libs/skincare-backend-0.1.0.jar

./gradlew smoke                  # 실행 중인 서버 전체 흐름 점검 (SMOKE_BASE_URL)
AI_CONTRACT_URL=http://127.0.0.1:8000 AI_CONTRACT_TOKEN=… ./gradlew aiContractTest   # 실제 AI 계약
./gradlew loadImage              # k6용 합성 이미지 → load/README.md
docker compose exec -T db psql -U skincare -d skincare -v since=<ISO> -f - < load/latency-report.sql   # ms 분포
```

마이그레이션은 `src/main/resources/db/migration/V<번호>__<설명>.sql`에 새 파일로 추가한다(적용된 파일은 고치지 않는다). V2가 기존 분석 행을 지우므로(TRD §8.3) 오래된 로컬 DB에 처음 띄우면 분석 기록이 사라진다 — `./gradlew seed`로 다시 넣는다.

## 구조 한눈에

```
src/main/java/com/aiskincare/backend/
  config/          env 검증(AppProperties), DATABASE_URL·Flyway, /api/v1 접두·인터셉터 순서, OpenAPI
  common/          에러 코드·ApiException·전역 예외 처리(/error 포함), 봉투, X-Request-Id·요청 로그 필터, 열거형(코드↔라벨 단일 출처)
  auth/, users/    가입·로그인·refresh(교체+재사용 감지)·로그아웃·내 정보·탈퇴, AuthInterceptor
  analyses/        POST·GET·이력·삭제·추이, AnalysisPresenter(상태별 응답), AnalysisGuardInterceptor, Submission, SkinMeasurer(측정 병렬 호출)·MeasurementScores(점수·등급 단일 계산)
  recommendation/  PostgreSQL 큐 워커(동시성 1), 기동 복구, 60분 만료
  aiclient/        AiClient → HttpAiClient(real) / FixtureAiClient(fixture), 오류 매퍼, 응답 검증, 설문·분류 → AI 요청
  system/          AI 헬스체크(30초), GET /system/status
  knowledge/       POST /knowledge/search → AI 피부 자료 검색 (동기, 분류용 타임아웃)
  tracking/        GET /tracking·/insights·/ingredient-candidates — 저장된 분석으로 매 요청 계산 (Timeline이 공통 계산, TRD §19)
  seed/            ./gradlew seed
src/main/resources/ application.yml, db/migration/(V1–V5), fixtures/ai/{disease-pipeline,knowledge,skin-metrics}/
src/test/java/…    *Test(단위), *IT(통합, @Tag("integration")), support/, tools/(SmokeFlow·LoadImage)
```

흐름: `POST /analyses` → (요청 안에서) AI `/infer/disease` 분류 → 저장(`QUEUED`) → 202 → 워커가 1초마다 `QUEUED` 1건 획득(`GENERATING`) → AI `/infer/disease-recommend` → `COMPLETED`(generated) / `WITHHELD`(uncertain·no_concern·quality_rejected) / `FAILED`. 앱은 `GET /analyses/{id}`를 폴링한다. POST·재요청·GET 응답은 같은 형태다.

## 절대 규칙

1. **얼굴 이미지는 디스크에 닿지 않는다.** multipart는 메모리에서만(`file-size-threshold` 11MB > 최대 10MB — 이 값을 낮추지 않는다). `transferTo`·임시 파일·파일 쓰기·캐시 금지. AI 분류 직후 버퍼 참조 해제(`Submission.releaseImage()`). 이미지를 로그·예외 메시지·에러 detail에 넣지 않는다.
2. **로그 금지 항목**: 이미지, 설문 원문(`note`·`currentProducts` 포함 전체), 비밀번호, 액세스·리프레시 토큰, 쿠키, `X-Internal-Token`, 요청/응답 본문, 분류 라벨·확률과 `guidance`·추천 문장. 이메일은 `d***@gmail.com`으로 마스킹(`MaskEmail`).
3. **응답은 봉투로만.** 성공 `{ success: true, data }`(204는 본문 없음), 실패는 `throw new ApiException(ErrorCode.Exxxx)` → `GlobalExceptionHandler`가 `{ success: false, error: { code, message, detail } }`. Spring·라이브러리 예외와 `/error`(필터·Tomcat 오류)도 봉투로 변환. 검증 실패는 400이 아니라 **422 E4002**.
4. **IDOR**: 분석 조회·삭제·재요청 쿼리는 전부 `user_id` 조건. 없거나 남의 것이면 똑같이 404 E4003. ULID 형식이 아닌 id도 404.
5. **AI 오류는 반드시 변환한다** (TRD §12.5). AI 401 → 클라이언트에 **503 E3001**(401을 내보내면 앱이 로그아웃시킴). 워커는 연결 오류·503만 5초 후 1회 재시도. **504·422·우리 쪽 타임아웃은 재시도 금지**(AI가 GPU 생성을 계속하므로 중복 생성). 본문에 `error.code`가 없는 5xx(Cloudflare HTML)는 연결 실패로 본다.
6. **분류 JSON은 반올림하지 않고 저장하고, 추천 호출·재시도 때 그대로 다시 보낸다.** 라벨만 넘기지 않고 6개 확률도 보낸다(AI가 합·최고 점수 일치를 검증). 재시도는 저장한 분류를 쓴다 — 이미지가 없으므로 분류를 다시 하지 않는다.
7. **분류→고민 매핑과 보류 판단(uncertain·no_concern·quality_rejected)을 백엔드에 복제하지 않는다.** `recommendationStatus`는 AI 응답 값 그대로 저장한다. 불확실한 분류도 일단 `QUEUED`로 접수하고 워커가 받은 응답으로 `WITHHELD`를 확정한다. 추천 요청에 `metrics`를 넣지 않는다.
8. **DB**: ORM 없이 `JdbcClient` + SQL. 스키마 변경은 Flyway 마이그레이션으로만(자동 생성 금지, 적용된 V 파일 수정 금지).
9. **큐는 PostgreSQL**(`FOR UPDATE SKIP LOCKED`). Redis·Bull 추가 금지. 워커 동시성은 1.
10. **API 계약(경로·필드·열거형·에러 코드·상태 코드)과 DDL을 마음대로 바꾸지 않는다.** 기준은 개정 수행계획서 부록 B와 TRD §10–§13이다(10/16 반영). 바꿔야 할 것 같으면 구현을 멈추고 사용자에게 알린다 — 명세 변경은 문서 먼저(TRD §18.3), 앱 DTO와 예시 JSON도 함께.
11. **비밀값·데이터 커밋 금지.** 레포가 Public이다. `.env`는 커밋하지 않고 `.env.example`엔 가짜 값만. 실제 얼굴 사진·AI허브 데이터·가중치·어댑터 금지. 테스트 이미지는 코드로 합성.
12. 백엔드가 만드는 문구(에러 message 등)는 문구 규칙을 지킨다: "진단·치료·처방·완치·개선됩니다·효과가 있습니다·질환명·정상/비정상" 금지 → "측정·관리·도움을 줄 수 있어요·트러블/민감함/붉은기". 분류 라벨(건선 등)·`guidance`·추천 문장은 AI 값을 그대로 전달한다 — 참고 결과로 보여 주는 것(‘모델 분류 점수’ 표기 등)은 앱 몫.
13. TRD §4에 없는 의존성을 추가할 때는 이유를 말한다.

## 코드 컨벤션

- Java 관례(클래스 PascalCase, 패키지는 기능별). 형식은 Spotless + google-java-format (`./gradlew spotlessApply`). DTO·행은 record.
- 외부 입력(AI 응답 포함)은 `JsonNode`로 받아 필드마다 검증한다(`AiResponseParser`). 바로 객체로 매핑해 믿지 않는다.
- JSON 필드 camelCase, 열거형 값 소문자 snake_case(`@JsonValue code()`), DB snake_case(SQL에 그대로). AI 요청·응답은 snake_case → 변환. **예외: 분석 `status`는 대문자**(`QUEUED`·`GENERATING`·`COMPLETED`·`WITHHELD`·`FAILED`, 개정 B.1 — DB 값도 같음).
- 열거형·라벨 표는 `common/enums/` 한 곳에만 둔다. 고민 라벨은 괄호·슬래시까지 원문 그대로("미백(색소침착/기미/칙칙함)"). 분류 라벨은 `DiseaseLabel`(코드 = AI `label_en`, 라벨 = AI `label`).
- 시간은 UTC로 저장, 응답은 `TimeUtil.toIsoUtc()`(밀리초 없음). KST는 일일 한도·배치 시각에만, UTC+9 고정.
- 여러 테이블을 쓰는 작업은 트랜잭션 하나로(`TransactionTemplate`).
- TRD의 **[개정]**은 개정 수행계획서에서 온 것이다. 팀 문서이므로 TRD의 다른 내용보다 우선한다.
- TRD의 **[구현 결정]**은 팀 문서에 없어서 TRD가 정한 값이다. 그대로 따르고, 팀 문서와 어긋나 보이면 구현을 멈추고 사용자에게 알린다.
- TRD의 **[앱 협의]**는 앱 담당과 합의해 API 계약에 더한 것이다(기존 동작 유지). SC-03에도 반영돼야 하므로 바꿀 때는 TRD 개정 이력에 남긴다.

## 테스트

- 기능마다 단위 테스트(`*Test`) + 통합 테스트(`*IT`, `IntegrationTestBase` 상속 — 실제 HTTP + PostgreSQL). 테스트 이름에 TC ID를 넣는다: `@DisplayName("TC-ANA-06: 진행 중 분석이 있으면 429 E4004")`. SC-08에 없는 개정 시험은 `(개정)`을 붙인다. 백엔드 TC 목록은 TRD §16.2.
- 통합 테스트는 `AI_MODE=fixture`, `APP_ENV=test`. 보류·실패·지연은 `X-Fixture-Scenario` 헤더(ok · uncertain · no-concern · quality-rejected · no-face · rec-timeout · rec-slow · ai-down · measure-real · measure-fail, 추적 API는 tracking-*). 설정이 다른 경우는 `@TestPropertySource`로 따로 띄운다.
- 워커는 자동 시작하지 않는다. 테스트에서 `RecommendationWorker.tick()`을 직접 부르고, 지연(재시도 5초·fixture 1초/60초)은 `FakeSleeper`가 기다리지 않고 기록만 한다(처리 중 상태가 필요하면 `holdSlow()` + 다른 스레드에서 `tick()`). 실제로 기다리는 테스트를 만들지 않는다.
- fixture JSON(`fixtures/ai/disease-pipeline/`)은 skincare-ai 기록 그대로다. 손으로 고치지 말고, 원본이 바뀌면 복사해 온 뒤 `AiResponseParserTest`(계약 테스트)를 돌린다.
- "끝났다"고 하기 전에 `./gradlew spotlessCheck test bootJar integrationTest`가 통과해야 한다.

## Git

- 사용자가 요청할 때만 커밋·푸시한다. 백엔드 작업은 `develop`에 푸시하고 **`main`에는 절대 푸시하지 않는다** (main 반영은 develop → main PR, 배포·발표 시점).
- 푸시는 SSH(`origin`의 push URL)로 한다. HTTPS 토큰에는 `workflow` 권한이 없어 `.github/workflows/` 변경이 거절된다.
- 따로 브랜치가 필요하면 `feat/{이슈번호}-{영문-요약}` (fix/ docs/ chore/ 도 같은 형식), develop에서 출발.
- 커밋 `<타입>: <무엇을 했는지 한 줄, 한국어> (#이슈번호)` — feat · fix · docs · refactor · test · chore. 한 커밋에 한 가지 변경.
- PR은 develop 대상, 400줄 이하 권장. 본문: 무엇을 · 왜 · 테스트 방법. API·DB가 바뀌면 문서도 같은 PR에서.

## 자주 틀리는 것

- POST /analyses의 순서(인증 → E4004 → E3003 → E3001 → 파일 수신 → 형식 검증 → AI 분류)는 인터셉터(`AuthInterceptor` 0 → `AnalysisGuardInterceptor` 1)가 컨트롤러 인자 해석 **전에** 돌고 multipart를 지연 파싱(`resolve-lazily`)해서 지킨다. 그래서 `@PostMapping`에 `consumes`를 두지 않는다 — 두면 Content-Type 불일치가 인증보다 먼저 판정된다.
- 업로드 한도 초과(`MaxUploadSizeExceededException`) → 413 E2003 (500이 아님). 이미지 형식은 확장자·mimetype이 아니라 시그니처(`FF D8 FF`, `89 50 4E 47`)로 판별.
- `survey`는 multipart 안의 JSON 문자열이다. 파싱 실패도 E4002. 오류 필드는 `survey.gender`처럼 접두. `deviceType`은 더 받지 않는다(보내도 무시).
- 설문 → AI 변환: `skinType`은 코드 그대로(AI가 `dry`·`건성` 모두 인식), `concerns` → **`selfReportedConcerns`** 한글 라벨(없어도 `[]`로 보냄). 고민 코드를 그대로 보내면 AI가 인식하지 못한다.
- AI는 `skin_type`·`concerns`를 한글 라벨로 준다 → 코드로 바꿔 저장. 표에 없는 값이면 FAILED E4001 + ERROR 로그.
- 보류(`WITHHELD`)는 실패가 아니다: `recommendation: null` + AI `guidance`, `error`는 null이고 재요청 대상도 아니다(409 E4005). 재요청은 `FAILED`만.
- `generated`인데 `recommendation`이 null이거나, 보류인데 객체가 오면 AI 응답 위반 → FAILED E4001.
- JSONB는 키 순서를 보존하지 않는다 — `disease_probabilities`는 읽은 뒤 `DiseaseLabel` 순서로 다시 놓는다. 확률·confidence는 DOUBLE PRECISION·JSONB에 그대로 둔다(NUMERIC(p,s)로 자르면 AI 검증에 걸릴 수 있음).
- 평균 추천 시간(예상 대기)은 `COMPLETED`만으로 계산한다 — 보류는 GPU 생성 없이 바로 끝나 평균을 낮춘다.
- AI `/health`는 `status: ok`여도 `disease_loaded`가 false면 비가용으로 본다(분류기 꺼짐 → `/infer/disease` 503 E3001). fixture 응답의 분류 `model_version`은 47자라 길이 제한은 80자다.
- 리프레시 쿠키 `Path=/api/v1/auth`. 지울 때도 같은 Path. 교체된 토큰이 다시 오면 그 사용자 토큰 전부 폐기.
- `X-Client: ios`·`android`면 login·refresh 응답 `data`에 `refreshToken`을 더한다(쿠키도 그대로 보냄). refresh·logout은 쿠키가 없으면 본문 `{ refreshToken }`을 받고, 둘 다 있으면 **쿠키 우선**. 본문 토큰도 교체·재사용 감지·해시 저장 규칙이 똑같다. 허용 `X-Client` 값은 `auth/ClientType` 한 곳에만 (`ios`·`android`).
- 로그인 실패는 E1003, 토큰 없음·만료·위조는 E1001. 앱은 E1001에서만 refresh하므로 섞지 않는다.
- 로컬 HTTP(시뮬레이터·실기기)에서는 `Secure` 쿠키가 전달되지 않는다 → 개발 중엔 `COOKIE_SECURE=false`. production은 항상 true. (iOS 앱은 본문 `refreshToken`을 쓰므로 이 설정과 무관하게 refresh가 된다.)
- 클라이언트 IP는 `CF-Connecting-IP` → (`TRUST_PROXY`면) `X-Forwarded-For` 첫 값 → 연결 주소 (`ClientIp`). 모든 요청이 nginx·터널에서 와서 연결 주소만 보면 전원이 같은 IP다.
- 앱은 HEIC를 JPEG로 바꿔 보내야 한다. HEIC가 오면 415 E2004가 정상 동작이다(백엔드가 변환하지 않는다).
- 로컬 실기기 테스트: Tomcat은 기본으로 모든 인터페이스에서 받는다(`server.address`를 정하지 않는다).
- 로그: `requestId`·`userId`·`analysisId`는 MDC에 있다. 같은 키를 `addKeyValue`로 또 넣으면 구조화 로그가 **그 줄을 통째로 버린다** (PrivacyIT가 확인).
- springdoc은 OpenAPI 3.0으로 낸다(앱 타입 생성). 참조 타입 필드의 `@Schema(nullable = true)`는 swagger-core가 버리므로 `NullableRefCustomizer`가 `allOf` + `nullable`로 바꾼다(`recommendation`·`error`). `@CurrentUser` 매개변수는 문서에서 숨긴다.
- JWT 비밀키는 32자 이상(HS256 키 256비트), 액세스·리프레시가 달라야 기동한다.
- 워커가 결과를 저장할 때 `UPDATE … WHERE id=$1 AND status='GENERATING'`이 0행이면(탈퇴·삭제됨) 결과를 버린다. FK 오류로 500을 내지 않는다.
- POST·retry의 `X-Fixture-Scenario`는 워커까지 전달돼야 한다 → 분석 id별 메모리 맵. production에선 헤더를 무시.
- 지식 검색 AI 응답도 `AiResponseParser.knowledge`로 필드별 검증한다 — https가 아닌 출처는 빼고, `answerSourceId`가 남은 출처에 없으면 E4001. 화면이 기다리는 요청이라 추천용 클라이언트(130초)가 아니라 분류용을 쓰고, 오류는 분류 매핑(`AiErrorMapper.classify`)을 쓴다. 검색어는 로그에 남기지 않는다.
- 측면 사진(`captureView=side`)은 `/infer/disease/side`로 보내고, health `side_dino_loaded`가 없으면 503 E3001로 막는다. fixture는 측면 모델이 있다고 보고한다.
- 피부 측정(`/infer/skin-metrics`)은 분류와 병렬이고 **실패해도 분석을 막지 않는다** — 오류 코드가 아니라 `measurement.unavailableReason`으로 남긴다. 측면 사진은 부르지 않는다(`not_supported`). 점수·등급은 `MeasurementScores` 한 곳에서만 계산하고 DB에는 AI 0–1 원본과 `overall_score`만 둔다. 지금 AI 측정 모델은 stub(`is_stub` → `isDemo: true`)이라 추이는 `current_is_demo`가 정상이다. `AI_SKIN_TIMEOUT_MS`는 10/16 전 분류 타임아웃 이름이었고 지금은 측정용이다.
- 피부 추적(15–17)은 새 테이블이 없는 계산형이다. 날짜·대표 분석·제품 이벤트는 `Timeline` 한 곳에서만 계산하고 15·16·17이 같이 쓴다. 성분 후보의 전성분 데이터는 미정이라 운영 카탈로그(`resources/tracking/ingredient-catalog.json`)가 비어 있다 — fixture 카탈로그를 운영에 쓰지 않는다. fixture `tracking-*`는 합성 기록을 실제 계산에 넣는 방식이라, 계산 규칙을 바꾸면 fixture 결과도 함께 바뀐다(`TrackingIT`가 기획 3.5 표를 확인).
- E2001(얼굴 미검출)은 AI에 아직 없다(iOS 앱이 촬영 단계에서 얼굴 가이드로 거른다). 매핑과 fixture `no-face`는 오류 경로 확인용으로만 남아 있다.
