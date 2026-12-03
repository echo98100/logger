# 작업 노트: 동작 방식과 남은 일

이 저장소를 다른 컴퓨터에서 이어서 작업할 때 보는 참고 문서다. 사용법과 설정은 [README](../README.md) 를 본다.

> 팀 고유 값(저장소 이름, 클러스터·네임스페이스, 네트워크 정보, 계정 정보)은 이 저장소에 넣지 않는다.
> 그런 값은 개인 인프라 정리 노트와 각자의 `config/application.yml`(Git 에 올라가지 않음)에 둔다.

---

## 1. 어떻게 돌아가나

```
[GitHub Actions]                                  [Jenkins]
     │                                                  │
     │ ① logger 가 2분마다 물어봄                         │ ① 빌드가 끝나면 Jenkinsfile post 블록이
     │   "최근 실행 중에 바뀐 거 있어?"                    │   결과·단계·콘솔 로그를 logger 로 보냄 (push)
     │                                                  │   (logger 가 Jenkins 에 닿으면 pull 도 가능)
     ▼                                                  ▼
┌──────────────────────────── logger (파드 하나) ────────────────────────────┐
│ ② 바뀐 실행만 job·step 조회. 실패한 job 이면 로그를 내려받음                 │
│ ③ 비밀값 가리기 → 실행·로그 저장 (메모리)                                   │
│ ④ 오류 구간 자르기 → AI 자동 분석 (백그라운드, 10~30초)                     │
│    쉬운 말 요약 · 핵심 오류 줄 · 원인 · 해결 순서와 명령                     │
└──────────────────────────────────────────────────────────────────────────┘
     ▼
⑤ 개발자가 logger 화면 접속 → 개요에 "해결이 필요한 실패"로 보임
⑥ 실행 상세: ① 어디서 멈췄나 → ② 로그에서 문제인 부분 → ③ 왜 실패했고 어떻게 고치나
```

### 시간으로 보면 (PR 검사가 10:00:30 에 실패한 경우)

| 시각 | 일어나는 일 |
| --- | --- |
| 10:00:30 | GitHub Actions 에서 테스트 실패 |
| 10:02 전후 | logger 가 다음 확인 때 발견 → 로그를 받아 오류 구간을 자르고 AI 분석 시작 |
| 10:02 + 10~30초 | AI 분석 끝 (1원 미만) |
| 개발자가 열 때 | 화면에 "주문 취소 테스트에서 재고 값이 달라요" 같은 요약, 핵심 줄, 해결 명령이 이미 있음 |

Jenkins 배포는 push 방식이라 빌드가 끝나는 즉시 들어온다.

### 자동인 것과 아닌 것

| 단계 | 지금 | 이유 |
| --- | --- | --- |
| 수집 | 자동 (GHA 2분 간격, Jenkins push 는 즉시) | |
| 비밀값 가리기 | 자동 | 저장·표시·LLM 전송 전에 |
| AI 분석 | 자동 (끝난 지 24시간 안의 실패) | 오래된 실패·하루 상한·호출 실패는 화면의 버튼으로 다시 요청 |
| 알림 (Slack 등) | **없음** | 아직 안 만듦 → [6. 다음 기능 후보](#6-다음-기능-후보) |

### 비용 (LLM)

- 기본 모델 `gpt-5-nano` (입력 100만 토큰당 $0.05, 출력 $0.40, 2026-12 기준 OpenAI 가격 페이지).
- 실제로 잰 한 번 분석 (2026-12-03, pytest 실패): 입력 약 1700 / 출력 약 700~1100 토큰 → 1원 미만. 서버 로그 `llm openai …: 입력 … / 출력 … 토큰` 으로 확인한다.
- 이미 분석한 실패는 다시 부르지 않고, 오류 구간이 같은 실패(반복 실패)는 이전 결과를 재사용한다. 하루 상한 50회 (`logger.llm.max-calls-per-day`).
- 재사용 캐시와 상한은 메모리에 있어서, 서버를 다시 켜면 24시간 안의 실패를 다시 분석한다.
- `gpt-5-nano` 는 가끔 해결 단계가 장황하거나 핵심 줄을 약하게 고른다. 품질이 아쉬우면 `logger.llm.model: gpt-5-mini` (몇 배 비싸지만 한 번에 몇 원 수준).

---

## 2. 지금 상태

**동작하는 것** (README 로드맵 "완료" 참고)
- 수집: GitHub Actions (pull), Jenkins (pull·push)
- 분석: 마스킹, 실패 구간 추출, AI 자동 분석 (OpenAI 호환). 규칙 기반 분류는 2026-12-03 에 없앴다 (실제 로그에서 잘 안 맞고, 처음 보는 실패는 어차피 AI 가 필요해서)
- 흐름 연결: 배포 커밋 메시지·로그의 이미지 태그 → 앱 커밋
- 화면: 개요, 실행 목록, 실행 상세, 커밋 흐름, 로그 뷰어
- 데모 데이터, Dockerfile, CI·릴리스 워크플로, 쿠버네티스 예시

**어떻게 확인했나**
- `./gradlew clean build` 통과 (테스트 35개)
- **실제 GitHub Actions** (2026-12-03): 팀 저장소 private repo 에서 실행 목록 수집, 실패 job 로그 다운로드(302 리다이렉트), 오류 구간 자르기, 이후 성공으로 "해결됨" 판정까지 확인
- **실제 OpenAI** (2026-12-03): `gpt-5-nano` + `reasoning_effort: low` + strict JSON 스키마가 그대로 동작. 자동 분석 → 화면 갱신까지 확인
- **CI 워크플로** (`ci.yml`): main push 에서 실제로 성공
- **실제 Jenkins pull** (2026-12-03): 로컬 Jenkins 2.5xx 에서 배포 잡 빌드 수집, `wfapi/describe` 단계 매핑, 배포 커밋 메시지 → 앱 커밋 추적으로 커밋 화면에 빌드(GHA) → 배포(Jenkins) 가 이어지는 것까지 확인. 이때 `tree=…{0,10}` 이 URI 템플릿 변수로 해석되던 버그를 고쳤다
- **실제 클러스터 배포 + Jenkins push** (2026-12-03): v0.1.0 이미지를 `/logger` 경로로 배포. 일부러 실패시킨 테스트 잡의 post 블록 push → 수신 → 실패 단계 추출 → AI 자동 분석까지 확인. 이때 wfapi 가 앞 단계 실패로 건너뛴 단계도 `FAILED` 로 주는 것을 발견해, 콘솔의 `Stage "X" skipped due to …` 로 건너뜀 처리하도록 고쳤다 (안 고치면 건너뛴 단계도 실패로 잡혀 AI 를 한 번 더 부름)
- **Docker 이미지** (2026-12-03): 로컬 빌드 후 `context-path: /logger` 로 띄워 probe·화면·비루트 실행 확인
- 화면은 헤드리스 Chrome 스크린샷으로 데스크톱·모바일 폭(500px)을 확인했다

**확인하지 못한 것**
- 실제 Jenkins 의 NOT_BUILT 판정 (토큰 만료 시 `ERROR:` 줄로 실패 처리되는지)
- `release.yml` 실제 실행

---

## 3. 다른 컴퓨터에서 이어서 하기

### 준비

| 필요한 것 | 버전 |
| --- | --- |
| JDK | 21 |
| Node | 20.19+ 또는 22.12+ (`frontend/.nvmrc` 는 24) |
| Docker | 이미지 빌드 확인용 |
| Gradle | 설치 불필요 (`./gradlew` 가 받음) |

### 받아서 띄우기

```bash
git clone <이 저장소 주소> logger && cd logger

# 1) 데모로 화면 확인 (설정·키 없이)
./gradlew bootRun --args='--spring.profiles.active=demo'
# → http://localhost:8080

# 2) 테스트
./gradlew test

# 3) 내 설정 (Git 에 올라가지 않음)
cp config/application.example.yml config/application.yml
```

### Git 에 없어서 새로 만들어야 하는 것

| 무엇 | 위치 | 비고 |
| --- | --- | --- |
| 내 설정 | `config/application.yml` | 대상 저장소·잡·정규식. 예시 파일에서 복사 |
| 프로젝트 설명 | `config/context.md` | 선택. LLM 에 같이 줄 짧은 구조·제약 설명 (6000자까지) |
| 토큰 | 환경변수 | `LOGGER_GITHUB_TOKEN`, `LOGGER_JENKINS_USER`, `LOGGER_JENKINS_TOKEN`, `LOGGER_INGEST_TOKEN`, `OPENAI_API_KEY`. 로컬에서는 프로젝트 폴더의 `.env`(Git 무시)에 두고 `set -a; . ./.env; set +a` 후 실행 |

---

## 4. 확인 순서 (체크리스트)

순서대로 하면 문제가 생겼을 때 어디서 났는지 바로 안다.

- [x] **GitHub 수집** (2026-12-03 확인)
  - fine-grained PAT: Resource owner 를 **조직**으로, 대상 저장소만, **Actions: Read-only** (Contents 만 있으면 403)
  - `config/application.yml` 에 `logger.github.repositories` (owner, name, workflows, kinds)
  - `./gradlew bootRun` → 로그에 `github-actions: … 실행 N개 갱신`
  - 클러스터용으로는 Actions 읽기만 있는 logger 전용 PAT 를 따로 발급한다
- [x] **AI 분석** (2026-12-03 확인)
  - OpenAI 키: 팀 계정을 쓰더라도 **이 도구 전용 키를 따로 발급** (사용량 구분, 문제 시 이 키만 끌 수 있게)
  - `logger.llm.enabled: true` + `OPENAI_API_KEY` → 실패가 들어오면 자동 분석, 서버 로그에서 토큰 수 확인
  - 모델이 `reasoning_effort` 를 거부하면 `logger.llm.reasoning-effort: ''` 로 끈다
- [x] **Jenkins pull** (Jenkins 가 도는 맥에서, 2026-12-03 확인)
  - 조회 전용 Jenkins 사용자의 API 토큰 → `LOGGER_JENKINS_USER`, `LOGGER_JENKINS_TOKEN`
  - `logger.jenkins.url`, `jobs`, `kinds`, `logger.correlation.deploy-commit-message`
  - 배포 빌드가 들어오고, 커밋 화면에서 빌드 → 배포가 이어지는지 확인
- [x] **Jenkins push** (2026-12-03 클러스터에서 확인)
  - `logger.jenkins.mode: push`, `LOGGER_INGEST_TOKEN`
  - Jenkins credential 2개: `logger-ingest-token` (Secret text), `jenkins-api` (사용자·API 토큰)
  - Jenkinsfile 에 README "Jenkins push 설정" 의 `post` 블록 → 빌드 후 logger 로그에 `jenkins push: …`
- [ ] **Docker 이미지**: `docker build -t logger .` → `docker run -p 8080:8080 logger` 로 데모 프로필 확인
- [ ] **릴리스**: 저장소 공개 후 `git tag v0.1.0 && git push origin v0.1.0` → GHCR 에 이미지가 올라가는지, 패키지가 Public 인지 확인

---

## 5. 정할 것과 팀 저장소 작업

### 정할 것

- [ ] 라이선스 (MIT 등) → `LICENSE` 파일
- [ ] Java 패키지 이름 (`dev.logger` 그대로 둘지)
- [ ] 저장소 public 전환 시점 (전환 전에 Git 이력에 팀 정보·토큰이 없는지 한 번 더 확인)
- [ ] 기본 모델 (`gpt-5-nano` 그대로 둘지, 품질 때문에 `gpt-5-mini` 로 올릴지)
- [ ] 알림을 보낼 메신저 ([6](#6-다음-기능-후보))

### 팀 저장소에 넣을 것 (클러스터에 띄울 때)

이미지는 이 저장소 → GHCR → (ECR push 권한이 있는) 팀 모노레포 → 팀 레지스트리 순서로 들어간다.

| 저장소 | 넣는 것 |
| --- | --- |
| 팀 모노레포 | `logger/Dockerfile` 에 `FROM ghcr.io/<owner>/logger:<버전>` 한 줄, 빌드 워크플로의 서비스 목록·경로 필터에 `logger` 추가 |
| 매니페스트 저장소 | [deploy/kubernetes/logger.yaml](../deploy/kubernetes/logger.yaml) 을 바탕으로 Deployment·Service·ConfigMap, kustomization `resources`, Ingress 에 `/ci` 경로 |
| 매니페스트 저장소의 Jenkinsfile | push `post` 블록 |
| 클러스터 (Git 아님) | `kubectl create secret generic logger-secrets ...` (GitHub PAT, 수집 토큰, OpenAI 키) |

순서: 이미지 먼저 (모노레포 머지 → 이미지 태그 커밋 확인) → 그다음 매니페스트. 순서를 바꾸면 이미지를 못 받는다.

클러스터에서 `api.github.com`, `api.openai.com` 으로 나가는 통신이 되는지 먼저 확인한다.

---

## 6. 다음 기능 후보

| 기능 | 내용 | 메모 |
| --- | --- | --- |
| **알림** | 새 실패가 생기면 Slack·Discord 채널로 "Backend CI #212 실패: 테스트 실패 … → logger 링크" | 체감이 가장 큼. 같은 원인 반복은 한 번만 알림. 보내는 방향(logger → 메신저)이라 Ingress 제한과 상관없음 |
| 긴 로그 가상 스크롤 | 수만 줄 로그도 부드럽게 | 지금은 전부 그림 |
| 저장소를 DB 로 | 재시작해도 유지 | `RunStore` 인터페이스만 새로 구현. push 로 받은 Jenkins 로그는 지금 재시작하면 사라짐 |
| 다른 LLM 제공자 | Anthropic 등 | `LlmAnalyzer` 구현 하나 추가 + `logger.llm.provider` |

---

## 7. 주요 파일 위치

| 무엇 | 위치 |
| --- | --- |
| 수집기 | `src/main/java/dev/logger/collect/` (`github/`, `jenkins/`) |
| 저장 흐름 (마스킹 → 저장 → 분석) | `src/main/java/dev/logger/ingest/RunIngestor.java` |
| 마스킹·구간 추출 | `src/main/java/dev/logger/analysis/` |
| LLM (자동 분석·재사용·상한) | `src/main/java/dev/logger/analysis/llm/` (프롬프트: `LlmPrompt.java`) |
| 실패 카드 화면 | `frontend/src/components/FailurePanel.tsx` |
| 흐름·반복·해결 계산 | `src/main/java/dev/logger/insight/RunInsights.java` |
| 데모 데이터 | `src/main/java/dev/logger/demo/`, `src/main/resources/demo/` |
| 화면 | `frontend/src/` (`pages/`, `components/`) |
| 설정 예시 | `config/application.example.yml` |
| 배포 예시 | `deploy/kubernetes/logger.yaml`, `.github/workflows/` |
