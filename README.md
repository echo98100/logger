# logger

GitHub Actions 와 Jenkins 의 CI/CD 로그를 한 화면에 모으고, 실패한 실행의 원인과 해결 방법을 알려 주는 도구.

> **상태: 개발 초기.** 화면·조회 API·메모리 저장은 동작하고, 수집과 자동 분석은 아직이다. 데모 데이터로 화면을 볼 수 있다 ([실행](#실행)). 구현된 것은 [로드맵](#로드맵)에서 체크로 표시한다.

---

## 왜 만드나

- CI 는 GitHub Actions 에, CD 는 Jenkins 에 있으면 로그가 두 군데로 흩어진다. Jenkins 가 내부망이나 개인 PC 에 있으면 팀원 대부분은 CD 로그를 아예 볼 수 없다.
- CI/CD 에 익숙하지 않은 사람은 실패했을 때 어느 로그의 어느 줄을 봐야 하는지부터 막힌다.
- 같은 원인(토큰 만료, 이미지 태그 중복, 포맷 검사 실패 등)으로 반복해서 실패하는데, 매번 사람이 로그를 읽고 같은 답을 찾는다.

logger 는 흩어진 실행을 **커밋 sha 하나로 이어서** "PR → 빌드 → 배포"를 한 줄로 보여 주고, 실패한 구간만 잘라 **알려진 패턴이면 바로 원인과 해결 방법을** 보여 준다. 처음 보는 실패는 나중에 LLM 분석으로 넘긴다.

## 주요 기능 (계획)

| 기능 | 내용 |
| --- | --- |
| 수집 | GitHub Actions (REST API polling), Jenkins (API polling 또는 Jenkins 가 보내 주는 push) |
| 실행 연결 | 커밋 sha 로 CI 실행 → 이미지 태그 → 배포 커밋 → CD 실행을 묶음. 연결 규칙은 설정으로 지정 |
| 실패 구간 추출 | 실패한 step·stage 만, 오류 줄과 그 앞 일정 줄 수만 잘라 냄 |
| 규칙 분류 | 정규식 규칙으로 알려진 실패를 먼저 분류. 기본 규칙 + 사용자 규칙 파일 |
| 비밀값 마스킹 | 저장·표시·외부 전송 전에 토큰·키 패턴을 한 번 더 가림 |
| 화면 | 아래 [화면](#화면) 참고 |
| LLM 분석 | 인터페이스만 먼저 둠. 제공자는 나중에 선택 (기본 꺼짐) |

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
  ┌─────────────── 수집 (Collector) ───────────────┐
  │ GitHubActionsCollector   pull: REST API polling  │
  │ JenkinsCollector         pull: Jenkins API polling│
  │                          push: /api/ingest/jenkins│
  └───────────────────────┬─────────────────────────┘
                          ▼  출처별 응답 → 공통 모델로 변환
                ┌───────────────────┐
                │ 공통 모델           │  Run / Stage / LogChunk / Failure
                └─────────┬─────────┘
                          ▼
                ┌───────────────────┐
                │ 저장소 (RunStore)   │  지금은 메모리 캐시 (Caffeine)
                └─────────┬─────────┘
          ┌───────────────┼────────────────┐
          ▼               ▼                ▼
     실행 연결         실패 분석           화면 · API
   (sha 로 묶기)   1) 실패 구간 추출
                   2) 마스킹
                   3) 규칙 분류
                   4) (선택) LLM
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

1. **잘라 내기**: 실패한 Stage 의 로그에서 `##[error]`, `ERROR`, `FAILED`, `Exception` 같은 줄과 그 앞 N 줄 (기본 40).
2. **마스킹**: `ghp_…`, `github_pat_…`, `AKIA…`, `eyJ…`(JWT), `sk-…`, `password=…`, `Authorization: …` 등. GHA·Jenkins 의 자동 가림에만 의존하지 않는다.
3. **규칙 분류**: 기본 규칙(ImagePullBackOff, OOMKilled, 포맷·린트 실패, 테스트 실패, 인증 실패 등)과 사용자 규칙 파일. 맞으면 규칙의 원인·해결 방법을 그대로 보여 준다.
4. **LLM (선택)**: 규칙에 안 맞는 실패만. 사용자가 버튼을 눌렀을 때만 호출하고, 결과는 캐시한다. 결과 형식은 `분류 / 한 줄 요약 / 원인 / 해결 방법 / 확신도 / 사람이 확인할 것` 으로 고정한다.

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
├── src/main/java/…        # Spring Boot (수집 · 분석 · API)
├── src/main/resources/
│   └── application.yml
├── src/test/java/…
├── frontend/              # React (Vite, TypeScript)
│   ├── src/
│   ├── package.json
│   └── vite.config.ts
├── build.gradle           # frontend 빌드 포함
└── Dockerfile
```

---

## 설정

설정은 `application.yml` 하나로 하고, 토큰은 환경변수로 넣는다. 아래 값은 예시다.

```yaml
server:
  servlet:
    context-path: /ci            # 다른 서비스와 도메인을 나눠 쓸 때 (기본은 /)

logger:
  github:
    token: ${LOGGER_GITHUB_TOKEN}
    poll-interval: 2m
    repositories:
      - owner: my-org
        name: my-app
        workflows: [ci.yml, deploy.yml]   # 비우면 전체
      - owner: my-org
        name: my-manifests

  jenkins:
    mode: pull                    # pull | push
    url: http://localhost:8080    # pull 모드에서 사용
    username: ${LOGGER_JENKINS_USER}
    api-token: ${LOGGER_JENKINS_TOKEN}
    poll-interval: 2m
    jobs: [deploy]
    ingest-token: ${LOGGER_INGEST_TOKEN}  # push 모드에서 Jenkins 가 보낼 토큰

  correlation:                    # 실행을 잇는 규칙
    deploy-commit-message: '^deploy: (?<services>.+) (?<sha>[0-9a-f]{7,40})$'
    image-tag: '^(?<service>[a-z0-9-]+)-(?<sha>[0-9a-f]{40})$'

  analysis:
    context-lines: 40
    rules-file: /config/rules.yaml        # 사용자 규칙 (선택)
    project-context-file: /config/context.md  # LLM 에 같이 줄 프로젝트 설명 (선택)

  store:
    max-runs: 2000
    max-log-bytes-per-stage: 2MB  # 단계 하나의 로그. 넘으면 뒤쪽(오류가 있는 쪽)을 남김
    max-total-log-bytes: 64MB     # 전체 로그. 넘으면 오래 안 본 것부터 버림
    retention: 7d

  masking:
    extra-patterns: []            # 팀 고유 비밀값 패턴 추가

  llm:
    enabled: false
```

### 필요한 토큰

| 환경변수 | 용도 | 권한 |
| --- | --- | --- |
| `LOGGER_GITHUB_TOKEN` | GHA 실행·로그 조회 | fine-grained PAT, 대상 저장소만, **Actions: Read-only**, Metadata: Read-only |
| `LOGGER_JENKINS_USER`, `LOGGER_JENKINS_TOKEN` | Jenkins 조회 (pull) | 조회만 가능한 Jenkins 사용자의 API 토큰 |
| `LOGGER_INGEST_TOKEN` | Jenkins → logger 전송 (push) | 임의의 긴 문자열. Jenkins credential 과 logger 양쪽에 같은 값 |

### 사용자 규칙 파일

```yaml
# rules.yaml
- id: kubeconfig-token-expired
  stage: "클러스터 접속 확인"        # 생략하면 모든 단계
  match:                            # 하나라도 맞으면 적용
    - 'Unauthorized'
    - 'provide credentials'
  title: kubeconfig 토큰 만료
  cause: 클러스터 접속 토큰의 유효 기간이 지났다.
  fix: |
    토큰을 새로 발급받아 kubeconfig 에 넣은 뒤 잡을 다시 실행한다.
```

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

# 이미지
docker run -p 8080:8080 \
  -e LOGGER_GITHUB_TOKEN=... \
  -v $PWD/config:/config \
  -e SPRING_CONFIG_ADDITIONAL_LOCATION=/config/application.yml \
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
          curl -sf -u "$J_USER:$J_TOKEN" "${BUILD_URL}api/json"   > logger-build.json
          curl -sf -u "$J_USER:$J_TOKEN" "${BUILD_URL}consoleText" > logger-console.txt
          curl -sf -X POST "https://<logger 주소>/api/ingest/jenkins" \
            -H "Authorization: Bearer $LOGGER_TOKEN" \
            -F "build=@logger-build.json" \
            -F "console=@logger-console.txt" \
            -F "result=$BUILD_RESULT" \
            || echo "logger 전송 실패 (빌드 결과에는 영향 없음)"
          rm -f logger-build.json logger-console.txt
        '''
      }
    }
  }
}
```

- `post` 는 빌드가 끝나기 직전에 실행되므로 콘솔 로그의 마지막 몇 줄(`Finished: …`)은 빠진다. 결과는 `result` 로 따로 보낸다.
- 전송이 실패해도 빌드를 실패시키지 않는다.

---

## 다른 환경에 끼워 쓰기

logger 이미지는 GHCR 에 버전별로 올라간다. 클러스터가 특정 레지스트리(예: 사내 ECR)에서만 이미지를 받는다면, 그 레지스트리에 push 권한이 있는 저장소에서 다시 빌드해 옮긴다.

```dockerfile
# 내 서비스 저장소의 logger/Dockerfile
FROM ghcr.io/<owner>/logger:0.1.0
```

기존 빌드 파이프라인이 이 폴더를 다른 서비스처럼 빌드해 자기 레지스트리에 올린다. 버전을 올릴 때는 이 한 줄만 바꾼다.

### 쿠버네티스에 올릴 때

| 항목 | 권장 |
| --- | --- |
| 설정 | ConfigMap 으로 `application.yml`·`rules.yaml`·`context.md` 를 `/config` 에 마운트, `SPRING_CONFIG_ADDITIONAL_LOCATION=/config/application.yml` |
| 토큰 | Secret → 환경변수 |
| replicas | **1** (메모리 저장이라 여러 개 띄우면 파드마다 데이터가 다름) |
| resources | requests `100m / 384Mi`, limits `300m / 512Mi`, JVM `-XX:MaxRAMPercentage=75` |
| probe | Spring Boot 는 CPU 가 적으면 기동이 느리므로 `startupProbe` 를 넉넉하게 (예: 10초 간격 12회) |
| 경로 | 도메인을 나눠 쓰면 `server.servlet.context-path` 와 Ingress 경로를 맞춤. 화면도 실행 시 이 경로를 따라감 |
| 네트워크 | 클러스터에서 `api.github.com` 으로 나가는 통신이 되어야 함 |

---

## 알려진 한계

- **메모리 저장**: 재시작하면 수집한 데이터가 사라진다. GHA 는 API 로 다시 가져오지만, push 로 받은 Jenkins 로그는 복구할 수 없다.
- **보관 기간**: 원본 로그는 GHA 기본 90일, Jenkins 는 잡의 빌드 보관 설정을 따른다.
- **polling 지연**: 웹훅을 쓰지 않으므로 실행이 끝나고 화면에 보이기까지 poll 간격만큼 늦다.
- **GitHub API 한도**: 인증 시 시간당 5000회. 저장소·워크플로가 많으면 poll 간격을 늘린다.

## 보안

- 토큰은 조회 전용으로 발급한다. 설정 파일·로그·저장소에 토큰 값을 넣지 않는다.
- push 엔드포인트는 `LOGGER_INGEST_TOKEN` 없이는 받지 않는다.
- 로그는 저장·표시·LLM 전송 전에 마스킹한다.
- 이 저장소에는 특정 조직의 계정 ID, 내부 주소, IP 같은 정보를 넣지 않는다. 팀 고유 값은 각자의 설정 파일에 둔다.

---

## 로드맵

**1단계: 로컬에서 수집과 화면**
- [x] 백엔드 뼈대 (Spring Boot, Gradle, 패키지 구조)
- [x] 프론트 뼈대 (React, Vite, TypeScript), Gradle 빌드에 포함, base path·SPA fallback
- [x] 공통 모델, `RunStore` (메모리)
- [x] 수집기 인터페이스와 스케줄러
- [ ] GitHub Actions 수집 (실행 목록, job·step, 로그)
- [ ] Jenkins 수집 pull (빌드 목록, stage, 콘솔 로그)
- [x] 조회 API (`/api/status`, `/api/overview`, `/api/runs`, `/api/runs/{id}`, `/api/runs/{id}/stages/{stageId}/log`, `/api/commits/{sha}`)
- [x] 화면: 개요, 실행 목록, 실행 상세(실패 원인·해결 방법·반복·해결 여부), 커밋 흐름
- [x] 로그 뷰어 (묶음 접기·펼치기, 오류 줄 표시·이동)
- [ ] 로그 뷰어: 긴 로그 가상 스크롤
- [x] 데모 데이터 (`demo` 프로필)

**2단계: 실패 분석**
- [ ] 실패 구간 추출
- [ ] 마스킹
- [ ] 기본 규칙 + 사용자 규칙 파일
- [x] 같은 커밋의 실행 묶기·반복 실패 찾기·이후 성공 찾기 (`traceSha`, 규칙 id 기준)
- [ ] 배포 커밋 메시지·이미지 태그에서 `traceSha` 뽑기 (`correlation` 설정)

**3단계: 배포**
- [ ] Jenkins push 수집 (`/api/ingest/jenkins`)
- [x] Dockerfile
- [ ] GHCR 릴리스 워크플로
- [ ] 쿠버네티스 배포 예시

**4단계: LLM**
- [ ] `LlmAnalyzer` 구현 (제공자 선택)
- [ ] 결과 캐시, 사용량 제한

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
| 단계별 상태 | `GET /job/{job}/{n}/wfapi/describe` (Pipeline Stage View 플러그인) |

## 라이선스

미정 (공개 전에 정한다).
