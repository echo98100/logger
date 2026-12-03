# logger

GitHub Actions 와 Jenkins 의 CI/CD 로그를 한 화면에 모으고, 실패한 실행의 원인과 해결 방법을 알려 주는 도구.

> **상태: 개발 중 (0.1.0 전).** 수집(GitHub Actions, Jenkins pull·push), 실패 구간 추출·마스킹·규칙 분류, LLM 분석, 화면이 동작한다. 실제 GitHub·Jenkins·OpenAI 와의 연동은 단위 테스트와 가짜 서버로만 확인했다. 데모 데이터로 화면을 볼 수 있다 ([실행](#실행)). 동작 방식과 남은 확인 순서는 [docs/HANDOFF.md](docs/HANDOFF.md).

---

## 왜 만드나

- CI 는 GitHub Actions 에, CD 는 Jenkins 에 있으면 로그가 두 군데로 흩어진다. Jenkins 가 내부망이나 개인 PC 에 있으면 팀원 대부분은 CD 로그를 아예 볼 수 없다.
- CI/CD 에 익숙하지 않은 사람은 실패했을 때 어느 로그의 어느 줄을 봐야 하는지부터 막힌다.
- 같은 원인(토큰 만료, 이미지 태그 중복, 포맷 검사 실패 등)으로 반복해서 실패하는데, 매번 사람이 로그를 읽고 같은 답을 찾는다.

logger 는 흩어진 실행을 **커밋 sha 하나로 이어서** "PR → 빌드 → 배포"를 한 줄로 보여 주고, 실패한 구간만 잘라 **알려진 패턴이면 바로 원인과 해결 방법을** 보여 준다. 처음 보는 실패는 버튼을 누르면 LLM 이 분석한다.

## 주요 기능

| 기능 | 내용 |
| --- | --- |
| 수집 | GitHub Actions (REST API polling, 실패한 job 로그만 내려받음), Jenkins (API polling 또는 Jenkins 가 보내 주는 push) |
| 실행 연결 | 커밋 sha 로 CI 실행 → 배포 커밋(메시지·이미지 태그) → CD 실행을 묶음. 연결 규칙은 정규식으로 지정 |
| 실패 구간 추출 | 실패한 step·stage 만, 오류 줄과 그 앞 일정 줄 수만 잘라 냄 |
| 규칙 분류 | 정규식 규칙으로 알려진 실패를 먼저 분류. 기본 규칙 29개 ([builtin.yaml](src/main/resources/rules/builtin.yaml)) + 팀 규칙 파일 |
| 비밀값 마스킹 | 저장·표시·외부 전송 전에 토큰·키 패턴을 한 번 더 가림 |
| 화면 | 아래 [화면](#화면) 참고 |
| LLM 분석 | 규칙에 안 맞는 실패를 버튼으로 분석. OpenAI 호환 API, 구조화 출력, 결과 재사용, 하루 상한 (기본 꺼짐) |

## 화면

CI/CD 가 실패해서 들어온 개발자가 **"뭐가 실패했지 → 내 코드 문제인가 → 어떻게 고치지 → 이미 해결됐나 → 내 커밋은 배포됐나"** 를 순서대로 바로 알 수 있게 짠다.

| 화면 | 보여 주는 것 |
| --- | --- |
| 개요 `/` | 지금 실패 중인 파이프라인 수, **해결이 필요한 실패** (같은 원인 반복은 한 줄로 묶고 횟수 표시), 파이프라인별 상태와 연속 실패 기간, 이후 성공해서 해결된 실패. 30초마다 갱신 |
| 실행 상세 `/runs/{id}` | 맨 위에 **이미 해결됨 / 아직 실패 중 / 같은 원인 반복** 안내 → **실패 원인** (분류: 코드·설정·인프라, 어디서, 원인, 복사할 수 있는 해결 명령, 주의할 점, 오류 로그 발췌) → 같은 커밋의 빌드 → 배포 흐름 → 단계 목록과 전체 로그 |
| 로그 뷰어 | 줄 번호, 오류 줄 빨간 표시, 첫 오류·이전·다음 오류로 이동, GHA `##[group]` 묶음 접기, 시각 표시·줄바꿈 전환 |
| 커밋 `/commits/{sha}` | "이 커밋 배포됐나" 한 줄 판정 (배포됨 / 배포 실패 / 배포 전 단계에서 멈춤 / 진행 중)과 시간순 흐름 |
| 실행 목록 `/runs` | 출처·결과·sha 로 거르기 |

디자인 원칙: 흑백 기본, 색은 성공(초록)·실패(빨강)에만 쓴다. 둥근 모서리·그라데이션·그림자 없음. 다크 모드는 시스템 설정을 따른다.

---

## 구조

```
  ┌─────────────── 수집 ─────────────────────────────┐
  │ GitHubActionsCollector    pull: REST API polling   │
  │ JenkinsCollector          pull: Jenkins API polling │
  │ JenkinsIngestController   push: /api/ingest/jenkins │
  └───────────────────────┬───────────────────────────┘
                          ▼  출처별 응답 → 공통 모델 (JenkinsMapper 는 pull·push 공용)
                ┌─────────────────────┐
                │ RunIngestor           │  1) 마스킹 (SecretMasker)
                │                       │  2) 실행·로그 저장
                │                       │  3) 실패 분석 (FailureAnalyzer: 구간 추출 + RuleEngine)
                └─────────┬───────────┘
                          ▼
                ┌─────────────────────┐
                │ RunStore              │  메모리 캐시 (Caffeine)
                └─────────┬───────────┘
          ┌───────────────┼──────────────────┐
          ▼               ▼                  ▼
   RunInsights        LlmService           화면 · API
   (흐름·반복·해결)   (버튼 → LLM 분석)
```

### 공통 모델

출처가 달라도 수집 직후 같은 모델로 바꾼다. 이후 단계는 출처를 신경 쓰지 않는다.

| 모델 | 주요 필드 |
| --- | --- |
| `Run` | 출처(`github-actions`/`jenkins`), 저장소, 파이프라인 이름, 종류(검사·빌드·배포), 실행 번호, 결과, 커밋 sha, 흐름을 잇는 앱 커밋 sha(`traceSha`), 브랜치, 계기(PR·push·정기 실행 등), 실행한 사람, 제목, 시작·종료 시각, 원본 링크 |
| `Stage` | 이름, 순서, 결과, 시작·종료 시각, 하위 단계 (GHA 의 job → step, Jenkins 의 pipeline stage) |
| `LogChunk` | 소속 Stage, 시작 줄 번호, 본문 (마스킹 후) |
| `Failure` | 실패한 Stage·step, 잘라 낸 로그, 분류 결과 (규칙 id 또는 LLM, 분류 `CODE`/`CONFIG`/`INFRA`, 제목, 원인, 해결 단계와 명령, 확신도, 주의할 점) |

결과가 실패가 아니어도 `Failure` 가 있으면 실패로 본다. 예: 토큰 만료로 배포를 건너뛴 Jenkins `NOT_BUILT`.

### 수집 방식: pull 과 push

- **pull**: logger 가 주기적으로 API 를 호출해 새 실행을 가져온다. 기본 방식.
- **push**: Jenkins 가 빌드 끝에 결과를 logger 로 보낸다. **logger 가 Jenkins 에 접근할 수 없을 때** 쓴다 (예: Jenkins 는 사내 PC 에 있고 logger 는 클러스터에 있는 경우).

| logger 실행 위치 | GitHub Actions | Jenkins |
| --- | --- | --- |
| Jenkins 와 같은 네트워크 (로컬 개발 등) | pull | pull |
| Jenkins 에 닿지 않는 곳 | pull | **push** |

push 로 보내는 내용은 pull 로 가져오는 Jenkins API 응답과 **같은 형식**이다. 그래서 두 모드가 같은 파서를 쓴다.

GitHub 웹훅은 쓰지 않는다. logger 가 외부에서 접근할 수 없는 곳에 떠 있어도 동작해야 하기 때문이다.

### 실행 연결 (sha)

```
커밋 sha
  → GHA 실행 (head_sha)
  → 이미지 태그 (예: <서비스>-<sha>)
  → 배포 커밋 메시지 (예: "deploy: backend abc1234")
  → Jenkins 실행 (changeSets 의 커밋)
```

배포 커밋 메시지·이미지 태그 형식은 팀마다 다르므로 **정규식으로 설정**한다 ([설정](#설정) 참고).

### 실패 분석 순서

1. **마스킹**: 저장하기 전에 `ghp_…`, `github_pat_…`, `AKIA…`, `eyJ…`(JWT), `sk-…`, 개인 키, `password=…`, `Authorization: …`, URL 안의 비밀번호를 `***` 로 바꾼다. GHA·Jenkins 의 자동 가림에만 의존하지 않는다. 팀 고유 패턴은 `masking.extra-patterns`.
2. **규칙 분류**: 팀 규칙 → 기본 규칙 순서로 처음 맞은 규칙을 쓴다. 정규식의 이름 있는 그룹(`(?<test>…)`)을 제목·원인·명령에 넣을 수 있다.
3. **잘라 내기**: 규칙이 맞은 줄 주변, 없으면 첫 `##[error]` 줄(없으면 마지막 오류 줄) 앞 N 줄(기본 40)과 뒤 5줄.
4. **LLM (선택)**: 규칙에 안 맞는 실패에서 사용자가 버튼을 눌렀을 때만. 아래 [LLM 분석](#llm-분석).

실패로 끝난 실행은 실패한 단계마다 분석한다. 건너뛴 실행(Jenkins `NOT_BUILT` 등)은 규칙이 맞을 때만 실패로 본다.

---

## 기술 스택

| 항목 | 선택 |
| --- | --- |
| 언어 · 프레임워크 | Java 21, Spring Boot 3 |
| 빌드 | Gradle |
| HTTP 호출 | Spring `RestClient` |
| 주기 작업 | `@Scheduled` |
| 저장 | 메모리 캐시 (Caffeine). `RunStore` 인터페이스 뒤에 두어 나중에 DB 로 바꿀 수 있게 함 |
| 화면 | React + TypeScript (Vite) |
| 화면 배포 | 빌드한 정적 파일을 Spring Boot jar 안에 넣어 같은 앱에서 서빙. **컨테이너 하나로 끝냄** (nginx 따로 안 띄움) |
| 프론트 빌드 | `./gradlew build` 가 `frontend/` 의 npm 빌드를 실행하고 결과를 jar 에 포함 |
| 이미지 | GHCR `ghcr.io/<owner>/logger:<버전>` |

React 는 브라우저에서 실행되므로 서버 리소스는 Thymeleaf 와 거의 같다. 서버는 JSON API 와 정적 파일만 내려준다.

### base path (경로 앞부분)

logger 를 `/ci` 같은 하위 경로에 띄워도 **이미지를 다시 빌드하지 않도록** 경로는 실행할 때 정한다.

- 서버: `server.servlet.context-path` 로 지정
- 화면: 빌드할 때 경로를 박아 넣지 않는다. 정적 파일은 상대 경로로 불러오고, 라우터와 API 호출은 서버가 `index.html` 에 넣어 주는 base path 를 쓴다.
- 화면 주소(`/runs/123` 등)로 바로 들어오거나 새로고침해도 서버가 `index.html` 을 돌려준다 (SPA fallback).

## 저장소 구조

```
logger/
├── src/main/java/dev/logger/
│   ├── collect/           # 수집기 (github, jenkins)
│   ├── ingest/            # 저장 흐름, 앱 커밋 잇기
│   ├── analysis/          # 마스킹, 구간 추출, 규칙, llm/
│   ├── insight/           # 흐름·반복·해결 계산
│   ├── store/  api/  web/  demo/  config/  model/
├── src/main/resources/
│   ├── application.yml
│   ├── rules/builtin.yaml # 기본 규칙
│   └── demo/              # 데모 로그
├── src/test/java/…
├── frontend/              # React (Vite, TypeScript)
│   ├── src/
│   ├── package.json
│   └── vite.config.ts
├── config/                # *.example.* 만 Git 에 (내 설정은 무시됨)
├── deploy/kubernetes/     # 배포 예시
├── .github/workflows/     # ci.yml, release.yml
├── build.gradle           # frontend 빌드 포함
└── Dockerfile
```

---

## 설정

설정은 `config/application.yml` 하나로 하고(실행 폴더의 `config/` 는 자동으로 읽힌다), 토큰은 환경변수로 넣는다. 전체 항목과 설명은 [config/application.example.yml](config/application.example.yml) 에 있다.

| 항목 | 설명 |
| --- | --- |
| `logger.github.repositories[]` | `owner`, `name`, `workflows`(파일 이름, 비우면 전체), `kinds`(워크플로 → `CHECK`·`BUILD`·`DEPLOY`) |
| `logger.jenkins` | `mode`(`pull`·`push`), `url`, `jobs`(폴더 안은 `folder/job`), `kinds`(잡 → 종류) |
| `logger.correlation` | `deploy-commit-message`: 배포 커밋 메시지에서 앱 커밋을 찾는 정규식, `image-tag`: 메시지로 못 찾으면 로그에서 찾는 정규식. 둘 다 이름 있는 그룹 `sha` 를 쓴다. 짧은 sha 는 수집한 실행의 전체 sha 로 넓힌다 |
| `logger.analysis` | `context-lines`, `rules-file`(팀 규칙), `project-context-file`(LLM 에 줄 프로젝트 설명), `max-failures-per-run` |
| `logger.store` | `max-runs`, `max-log-bytes-per-stage`(넘으면 뒤쪽을 남김), `max-total-log-bytes`, `retention` |
| `logger.masking.extra-patterns` | 팀 고유 비밀값 정규식 |
| `logger.llm` | `enabled`, `provider`(`openai`), `model`(기본 `gpt-5-nano`), `base-url`, `reasoning-effort`, `max-output-tokens`, `max-calls-per-day` |
| `server.servlet.context-path` | 하위 경로에 띄울 때 (예: `/ci`) |

### 필요한 토큰

| 환경변수 | 용도 | 권한 |
| --- | --- | --- |
| `LOGGER_GITHUB_TOKEN` | GHA 실행·로그 조회 | fine-grained PAT, 대상 저장소만, **Actions: Read-only**, Metadata: Read-only |
| `LOGGER_JENKINS_USER`, `LOGGER_JENKINS_TOKEN` | Jenkins 조회 (pull) | 조회만 가능한 Jenkins 사용자의 API 토큰 |
| `LOGGER_INGEST_TOKEN` | Jenkins → logger 전송 (push) | 임의의 긴 문자열. Jenkins credential 과 logger 양쪽에 같은 값 |
| `OPENAI_API_KEY` | LLM 분석 | 이 도구 전용 키를 권장 (다른 서비스와 사용량·한도가 섞이지 않게) |

### 팀 규칙 파일

기본 규칙보다 먼저 검사한다. 예시: [config/rules.example.yaml](config/rules.example.yaml)

```yaml
- id: team-kubeconfig-expired
  source: jenkins                   # 생략하면 모든 출처
  stage: "클러스터 접속 확인"        # 단계·스텝 이름 정규식. 생략하면 모든 단계
  match:                            # 하나라도 맞으면 적용
    - 'You must be logged in to the server'
  category: INFRA                   # CODE | CONFIG | INFRA
  title: "kubeconfig 토큰 만료로 배포를 건너뜀"
  cause: "..."
  fix:
    - text: "접속되는지 확인합니다."
      command: "kubectl auth can-i patch deployments"
  toCheck:
    - "토큰 값은 채팅·Git 에 올리지 마세요."
```

match 정규식의 이름 있는 그룹은 `{이름}` 으로 제목·원인·명령에 넣을 수 있다 (예: `(?<test>\S+) > .* FAILED` → `"테스트 실패: {test}"`).

## LLM 분석

규칙에 맞지 않은 실패에서 **"LLM 으로 분석" 버튼을 눌렀을 때만** 호출한다.

| 항목 | 내용 |
| --- | --- |
| 제공자 | OpenAI Chat Completions (`base-url` 을 바꾸면 같은 형식의 호환 API 도 가능). `LlmAnalyzer` 인터페이스로 다른 제공자를 추가할 수 있다 |
| 기본 모델 | `gpt-5-nano`, `reasoning-effort: low`, 출력 최대 1500 토큰 |
| 보내는 것 | 파이프라인·단계·스텝·브랜치·계기, **마스킹된 실패 구간만** (타임스탬프 제거), 선택한 프로젝트 설명. 전체 로그는 보내지 않는다 |
| 받는 것 | 구조화 출력(JSON 스키마, strict): 분류·제목·원인·해결 단계와 명령·확신도·확인할 것 → 규칙 결과와 같은 모양으로 화면에 표시 |
| 비용 줄이기 | 규칙으로 분류된 실패는 부르지 않음, 이미 분석한 실패는 다시 부르지 않음, 오류 줄이 같은 실패(반복 실패)는 이전 결과 재사용, 하루 호출 상한(`max-calls-per-day`, 기본 50) |
| 안전 | 로그 안의 지시문을 따르지 않도록 지시, 비밀값 출력 금지, 화면에 "AI 분석 결과는 틀릴 수 있음" 표시 |

호출마다 사용 토큰이 서버 로그에 남는다 (`llm openai gpt-5-nano: 입력 … / 출력 … 토큰`).

---

## 실행

필요한 것: JDK 21, Node 20.19+ 또는 22.12+ (`frontend/.nvmrc` 는 24). Gradle 은 wrapper(`./gradlew`)가 받는다.

```bash
# 내 설정 만들기 (config/application.yml 은 Git 에 올라가지 않고, 실행 시 자동으로 읽힌다)
cp config/application.example.yml config/application.yml

# 로컬 (전체를 한 번에: 화면까지 빌드해서 jar 로 실행)
export LOGGER_GITHUB_TOKEN=...
./gradlew bootRun
# http://localhost:8080
# 상태: http://localhost:8080/api/status, http://localhost:8080/actuator/health

# 데모 데이터로 화면 보기 (수집 설정 없이)
./gradlew bootRun --args='--spring.profiles.active=demo'
# 실패·해결·반복·미분류·실행 중 사례가 들어간 가짜 실행 18개 (시각은 "지금" 기준)

# 테스트
./gradlew test

# 화면 개발 (터미널 두 개)
./gradlew bootRun -PskipFrontend --args='--spring.profiles.active=demo'   # 1) 서버만 (API: localhost:8080)
cd frontend && npm install && npm run dev   # 2) Vite 개발 서버 (localhost:5173, /api 는 8080 으로 프록시)

# 이미지 (작업 폴더 /app 의 config/ 를 자동으로 읽는다)
docker run -p 8080:8080 \
  -e LOGGER_GITHUB_TOKEN=... \
  -v $PWD/config:/app/config:ro \
  ghcr.io/<owner>/logger:<버전>
```

---

## Jenkins push 설정

logger 가 Jenkins 에 접근할 수 없을 때 Jenkinsfile 에 추가한다. Jenkins 는 자기 API 로 이 빌드의 정보와 로그를 읽고, 그 응답을 그대로 logger 로 보낸다.

```groovy
post {
  always {
    withCredentials([
      string(credentialsId: 'logger-ingest-token', variable: 'LOGGER_TOKEN'),
      usernamePassword(credentialsId: 'jenkins-api', usernameVariable: 'J_USER', passwordVariable: 'J_TOKEN')
    ]) {
      withEnv(["BUILD_RESULT=${currentBuild.currentResult}"]) {
        sh '''
          TREE='number,url,result,building,timestamp,duration,description,actions[causes[_class,userName]],changeSets[items[commitId,msg,author[fullName]]]'
          curl -sfg -u "$J_USER:$J_TOKEN" "${BUILD_URL}api/json?tree=${TREE}" > logger-build.json
          curl -sf  -u "$J_USER:$J_TOKEN" "${BUILD_URL}wfapi/describe"       > logger-stages.json || echo '{}' > logger-stages.json
          curl -sf  -u "$J_USER:$J_TOKEN" "${BUILD_URL}consoleText"          > logger-console.txt
          curl -sf -X POST "https://<logger 주소>/api/ingest/jenkins" \
            -H "Authorization: Bearer $LOGGER_TOKEN" \
            -F "build=@logger-build.json" \
            -F "stages=@logger-stages.json" \
            -F "console=@logger-console.txt" \
            -F "result=$BUILD_RESULT" \
            || echo "logger 전송 실패 (빌드 결과에는 영향 없음)"
          rm -f logger-build.json logger-stages.json logger-console.txt
        '''
      }
    }
  }
}
```

- `post` 는 빌드가 끝나기 직전에 실행되므로 콘솔 로그의 마지막 몇 줄(`Finished: …`)은 빠진다. 결과는 `result` 로 따로 보낸다.
- 전송이 실패해도 빌드를 실패시키지 않는다.
- logger 쪽 설정: `logger.jenkins.mode: push`, `LOGGER_INGEST_TOKEN`. 콘솔은 최대 10MB 까지 받는다.

---

## 다른 환경에 끼워 쓰기

logger 이미지는 GHCR 에 버전별로 올라간다. 클러스터가 특정 레지스트리(예: 사내 ECR)에서만 이미지를 받는다면, 그 레지스트리에 push 권한이 있는 저장소에서 다시 빌드해 옮긴다.

```dockerfile
# 내 서비스 저장소의 logger/Dockerfile
FROM ghcr.io/<owner>/logger:0.1.0
```

기존 빌드 파이프라인이 이 폴더를 다른 서비스처럼 빌드해 자기 레지스트리에 올린다. 버전을 올릴 때는 이 한 줄만 바꾼다.

릴리스: `v*` 태그를 push 하면 [release.yml](.github/workflows/release.yml) 이 테스트 후 `ghcr.io/<owner>/<repo>:<버전>` (linux/amd64) 을 올린다.

### 쿠버네티스에 올릴 때

예시 매니페스트: [deploy/kubernetes/logger.yaml](deploy/kubernetes/logger.yaml) (ConfigMap·Deployment·Service)

| 항목 | 권장 |
| --- | --- |
| 설정 | ConfigMap 으로 `application.yml`·`rules.yaml`·`context.md` 를 `/app/config` 에 마운트 (자동으로 읽힘) |
| 토큰 | Secret → 환경변수 |
| replicas | **1** (메모리 저장이라 여러 개 띄우면 파드마다 데이터가 다름) |
| resources | requests `100m / 384Mi`, limits `300m / 512Mi`, JVM `-XX:MaxRAMPercentage=75` |
| probe | `/actuator/health/liveness`·`readiness`. Spring Boot 는 CPU 가 적으면 기동이 느리므로 `startupProbe` 를 넉넉하게 (예: 10초 간격 18회) |
| 경로 | 도메인을 나눠 쓰면 `server.servlet.context-path` 와 Ingress 경로를 맞춤. 화면도 실행 시 이 경로를 따라감 |
| 네트워크 | 클러스터에서 `api.github.com` (LLM 을 쓰면 `api.openai.com`) 으로 나가는 통신이 되어야 함 |

---

## 알려진 한계

- **메모리 저장**: 재시작하면 수집한 데이터가 사라진다. GHA 는 API 로 다시 가져오지만, push 로 받은 Jenkins 로그는 복구할 수 없다.
- **보관 기간**: 원본 로그는 GHA 기본 90일, Jenkins 는 잡의 빌드 보관 설정을 따른다.
- **polling 지연**: 웹훅을 쓰지 않으므로 실행이 끝나고 화면에 보이기까지 poll 간격만큼 늦다.
- **GitHub API 한도**: 인증 시 시간당 5000회. 저장소·워크플로가 많으면 poll 간격을 늘린다.
- **성공한 실행의 로그**: 메모리를 아끼려고 실패한 job·빌드의 로그만 내려받는다. 성공한 실행은 단계 정보와 원본 링크만 있다.
- **LLM 상한·재사용 캐시**: 메모리에만 있어서 재시작하면 초기화된다.

## 보안

- 토큰은 조회 전용으로 발급한다. 설정 파일·로그·저장소에 토큰 값을 넣지 않는다.
- push 엔드포인트는 `LOGGER_INGEST_TOKEN` 없이는 받지 않는다.
- 로그는 저장·표시·LLM 전송 전에 마스킹한다.
- 이 저장소에는 특정 조직의 계정 ID, 내부 주소, IP 같은 정보를 넣지 않는다. 팀 고유 값은 각자의 설정 파일에 둔다.

---

## 로드맵

**완료**
- [x] 서버·화면 뼈대, base path·SPA fallback, 메모리 저장
- [x] 수집: GitHub Actions (pull), Jenkins (pull·push)
- [x] 분석: 마스킹, 실패 구간 추출, 기본 규칙 29개 + 팀 규칙 파일
- [x] 흐름 연결: 배포 커밋 메시지·로그의 이미지 태그 → 앱 커밋, 반복 실패·이후 성공 찾기
- [x] LLM 분석 (OpenAI 호환, 구조화 출력, 재사용·하루 상한)
- [x] 화면: 개요, 실행 목록, 실행 상세, 커밋 흐름, 로그 뷰어
- [x] 데모 데이터 (`demo` 프로필), Dockerfile, CI·릴리스 워크플로, 쿠버네티스 예시

**남은 것**
- [ ] 실제 GitHub·Jenkins·OpenAI 로 확인 (지금은 테스트·가짜 서버로만 확인)
- [ ] 로그 뷰어: 긴 로그 가상 스크롤
- [ ] 다른 LLM 제공자 (`LlmAnalyzer` 구현 추가)
- [ ] 저장소를 DB 로 (재시작해도 유지)
- [ ] 라이선스 결정

## 참고: 사용하는 API

**GitHub Actions** (`Accept: application/vnd.github+json`)

| 용도 | API |
| --- | --- |
| 실행 목록 | `GET /repos/{owner}/{repo}/actions/runs` |
| job·step | `GET /repos/{owner}/{repo}/actions/runs/{run_id}/jobs` |
| job 로그 | `GET /repos/{owner}/{repo}/actions/jobs/{job_id}/logs` (302 → 다운로드 URL) |
| 실패 요약 줄 | `GET /repos/{owner}/{repo}/check-runs/{id}/annotations` |

**Jenkins**

| 용도 | API |
| --- | --- |
| 빌드 목록 | `GET /job/{job}/api/json?tree=builds[number,result,timestamp,duration,description,url]` |
| 빌드 상세 | `GET /job/{job}/{n}/api/json` |
| 콘솔 로그 | `GET /job/{job}/{n}/consoleText` |
| 단계별 상태 | `GET /job/{job}/{n}/wfapi/describe` (Pipeline Stage View 플러그인, 없으면 콘솔 전체를 단계 하나로) |

**logger API**

| 용도 | API |
| --- | --- |
| 상태 (수집기·LLM·규칙 수) | `GET /api/status` |
| 개요 | `GET /api/overview` |
| 실행 목록 / 상세 | `GET /api/runs?source=&result=&sha=&limit=` / `GET /api/runs/{id}` |
| 단계 로그 | `GET /api/runs/{id}/stages/{stageId}/log` |
| 커밋 흐름 | `GET /api/commits/{sha}` |
| LLM 분석 | `POST /api/runs/{id}/failures/{index}/analyze` |
| Jenkins push 수신 | `POST /api/ingest/jenkins` |
| 헬스체크 | `GET /actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` |

## 라이선스

미정 (공개 전에 정한다).
