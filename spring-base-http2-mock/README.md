# spring-base-http2-mock

Java 17 이상에서 실행하는 Spring Boot 3.5.16 기반 HTTP/1.1 · HTTP/2(TLS h2) · SSE · WebSocket mock webapp.

이 문서는 실행·설정·API 사용법을 다룬다. 내부 구성, 실행 수명주기와 검증 기록은 [project.md](project.md)를 참고한다.

## 빌드 및 실행

프로젝트 디렉터리에서 실행한다.

```powershell
# 최초 빌드: payload와 Netty mock 서버를 먼저 설치하고 response·caller가 내장된 Spring 앱을 빌드한다.
./scripts/Build-WithMockServers.ps1
java -jar target/spring-mock.jar
```

세 모듈의 테스트까지 실행하려면 `./scripts/Build-WithMockServers.ps1 -RunTests`를 사용한다. Node.js가 설치되어 있으면 caller와 mock 콘솔 JavaScript 테스트도 실행한다.
의존 모듈이 설치된 이후에는 이 모듈에서 일반 `mvn package`를 사용할 수 있다. 실행 중 JAR을 Windows에서 다시 빌드하려면 해당 서버를 먼저 종료한다.

기본 주소는 HTTP `http://localhost:8080`, HTTPS `https://localhost:8443`이다.
HTTPS 포트는 `--server.port=9443` 또는 `PORT`, HTTP 포트는 `--mock.http.port=9080` 또는 `HTTP_PORT` 환경변수로 변경한다.

```powershell
# 전체 통합 테스트 실행(실제 네트워크, SSE/WS 각각 약 10초)
mvn test -DskipTests=false
# 테스트 포함 패키징
mvn clean package -DskipTests=false
# 기본 install은 테스트 실행 생략
mvn install
# 브라우저 연결 상태 로직 회귀 테스트(Node.js 사용)
node --test src/test/js/test-console.test.cjs
node --test src/test/js/execute-console.test.cjs
```

`skipTests=true`가 기본값이므로 package도 테스트 실행을 생략한다. 테스트 컴파일은 수행한다.
package는 실행 JAR `spring-mock.jar`와 소스 JAR `spring-mock-sources.jar`를 만든다. 루트의 `README.md`, `project.md` 등 `*.md`는 JAR의 `META-INF/docs/spring-base-http2-mock/`에 포함된다.

루트의 `build.xml`은 `ant spring-base-http2-mock`으로 Maven `clean package`를 수행한 뒤 실행 JAR을 `runtime/sping-mock/`에 복사해 실행한다. `MVN_HOME`, `MVN_REPO`, `PROJECT_HOME` 환경변수와 루트 `settings.xml`을 사용한다. `mc.cmd`는 현재 디렉터리를 `PROJECT_HOME`으로 지정하고 `mock` 별칭을 등록한다. 이 실행 경로의 caller 데이터는 `runtime/sping-mock/data/`에 저장하며 `runtime/`은 Git에서 제외한다.

## Request Caller 통합 사용

Spring 앱 하나만 실행하고 [Request Caller](http://localhost:8080/caller/)를 열거나 기존 콘솔 상단의 **Request Caller 열기**를 누른다. caller는 이 프로젝트에 소스·테스트·UI·DB 스키마까지 모두 내장되어 별도 프로젝트·library JAR·8085 프로세스가 필요 없다. HTTPS `https://localhost:8443/caller/`에서도 사용할 수 있다.

시나리오 편집·YAML 가져오기/다운로드·반복/시간 기준 실행·취소·진행 SSE·이력·요청 본문·로그·HTML 보고서를 제공한다. 세부 사용법과 JSON 예제는 [caller 사용법](caller-README.md), 설계·개발내역은 [caller 설계](caller-project.md), 전체 파일 이관은 [이관 기록](caller-migration.md)을 참고한다. 테스트 대상으로 `http://127.0.0.1:8080` + `/api/echo`, Netty `http://127.0.0.1:28080`, response `http://127.0.0.1:28081`를 지정할 수 있다.

자체 서명 인증서를 쓰는 테스트 서버는 시나리오 편집에서 **HTTPS 인증서 검증 → 생략 (테스트용)** 을 선택한다. 기본값은 **검증**이며 JSON은 `"skipTlsVerification": true`, YAML은 `skipTlsVerification: true`로 생략할 수 있다. 취소한 시나리오는 종료 정리가 끝나면 다시 실행할 수 있다.

API는 기존 caller의 `/api/csrf`, `/api/example`, `/api/status`, `/api/scenarios/**`, `/api/runs/**`를 유지한다. 변경 요청은 `/api/csrf`에서 받은 세션 쿠키와 `X-CSRF-Token`을 함께 전달한다. caller 화면/API에만 보안 필터를 적용하며 기존 mock 요청은 종전대로 호출한다. caller API는 HTTP/1.1과 HTTPS HTTP/2를 지원하고 기존 mock `/api/*`의 HTTP/1.1 제한은 유지한다.

### Caller 실행 상세와 단위 요청 조회

실행 이력 목록의 **삭제** 버튼으로 종료된 이력을 삭제할 수 있다. 확인창에서 승인하면 해당 실행의 요청 결과, 보관 본문, 로그, 보고서 및 복구 journal을 함께 정리한다. 시나리오와 다른 실행 이력은 유지한다. 실행 중이거나 종료 저장이 진행 중인 이력은 삭제할 수 없다. 삭제는 복구할 수 없다.

API는 `DELETE /api/runs/{id}`이며 세션 쿠키와 `X-CSRF-Token`이 필요하다. 성공 시 200, 진행 중이면 409, 없는 이력이면 404를 반환한다.

실행 이력에서 실행을 선택하면 상태코드·오류별 요청 수, 지연·처리량, Path별 완료·성공·실패 결과를 grid table로 확인할 수 있다. 지연은 ms, 처리량은 req/s, 송수신 크기는 bytes로 표시하며 SSE로 집계가 갱신된다.

지연·처리량 표는 지표·값·단위의 세 열로 표시한다. 숫자 값은 우측 정렬하고 단위(ms, req/s, bytes, 건)는 별도 셀에서 좌측 정렬한다.

**단위 요청 조회**를 펼치고 응답코드(100~599), Worker 번호(1~32), 최소·최대 소요시간(ms)을 입력한 뒤 **조회**를 누른다. 조건은 AND로 적용되고 소요시간 경계값을 포함한다. 빈 조건은 제한하지 않는다. 요청 목록은 조회 후 표시하며, 페이지 이동은 마지막으로 조회한 조건을 유지한다. 다른 실행을 열면 조건·목록·요청 상세를 초기화한다. 행을 선택하면 요청 상세와 보관된 본문 다운로드 링크를 확인할 수 있다.

각 검색 입력창의 `×` 버튼은 해당 조건만 비운다. 변경한 조건은 **조회**를 눌러 적용한다. 시나리오 편집에서는 실행 기준 선택·Loop count·실행 시간을 한 줄로 표시하며, 선택한 실행 기준의 입력만 활성화한다. 좁은 화면에서는 해당 줄을 가로로 스크롤할 수 있다.

```text
GET /api/runs/{id}/requests?status=200&workerIndex=1&minElapsedMillis=0.5&maxElapsedMillis=100&page=0&size=20
```

기존 `pathId`, `success` 조건도 함께 사용할 수 있다. 검색은 DB에서 페이지 분할 전에 적용된다. 기존 DB는 시작 시 검색용 컬럼·인덱스를 추가하고 과거 요청의 JSON에서 값을 보완하므로 이전 이력에도 같은 조건을 사용할 수 있다.

기본 저장 위치는 **실행 디렉터리의 `data/caller/`**다. DB는 `data/caller/db/caller`, 본문·journal·로그는 같은 데이터 디렉터리 아래에 저장한다. `--caller.data-directory=D:/mock-data/caller`로 변경하면 기본 H2 URL도 해당 경로를 따른다. 외부 DB는 `spring.datasource.*`, DB 암호는 `CALLER_DB_PASSWORD`, 실행 한도는 `caller.*`로 설정한다. 스키마는 CallerStore가 Liquibase로 초기화하므로 `spring.liquibase.enabled=false`를 유지한다.

기존 caller의 로컬 데이터는 이 프로젝트의 `data/caller/`로 복사했다. 기존 프로젝트 디렉터리 전체의 검증된 보존본은 `.migration-archive/caller-original/`에 있으며 Git과 빌드 산출물에서 제외한다. `mvn clean`으로 이 보존본이나 runtime data가 삭제되지 않는다. 두 프로세스가 같은 H2 파일/데이터 디렉터리를 동시에 열지 않도록 한다. Spring 앱 종료 시 caller 실행과 전송·스크립트·SSE 자원도 정리한다.

## 여러 Mock 서버 동시 서비스

Response 서버는 `src/main/java/com/inzent/apim/utilities/http/mockserver/`의 내장 소스로 빌드한다. 이전 `http-mock-response-server` 모듈의 별도 빌드·설치·JAR 의존성은 제거했다. 상세 API 사용법은 [response 사용법](response-README.md), 원본 보존과 이관 범위는 [response 이관 기록](response-migration.md)을 참고한다.

단일 Spring Boot JAR을 실행하면 다음 서비스를 같은 JVM에서 시작한다. 기존 HTTP/HTTPS, HTTP/2, SSE 및 WS/WSS 경로와 동작은 유지된다.

| 서비스 | 기본 주소 | 기능 |
| --- | --- | --- |
| Spring HTTP / HTTPS | `localhost:8080` / `localhost:8443` | 기존 REST, HTTP/2, SSE, WebSocket 및 콘솔 |
| Netty HTTP mock | `127.0.0.1:28080` | 요청 헤더로 action 선택 |
| Response REPLY | `127.0.0.1:28081` | 전체 HTTP 요청 수신 후 설정된 상태·본문 응답 및 close |
| Response WAIT | `127.0.0.1:28082` | 데이터를 소비하며 클라이언트 EOF 대기, 응답 없음 |
| Response SLOW_READ | `127.0.0.1:28083` | 설정한 크기와 간격으로 느리게 읽기, 응답 없음 |
| Response PAYLOAD_SEQUENCE | `127.0.0.1:28084` | 요청마다 생성된 payload 목록의 다음 항목을 응답하고 연결 종료 |

추가 서버는 기본적으로 loopback에 바인딩하는 평문 HTTP/TCP 서비스다. HTTPS/HTTP/2는 기존 8443에서 제공한다.
콘솔의 **Mock 서비스 제어**에서 Netty와 response 엔진의 상태·주소를 확인하고 각각 시작·중지할 수 있다.
response의 REPLY·WAIT·SLOW 등 모든 바인딩은 하나의 실행기이므로 함께 제어한다. Spring HTTP/HTTPS와 테스트 콘솔은 계속 실행된다.
중지하면 해당 엔진의 연결·예약·스레드를 정리하고, 다시 시작하면 새 객체로 서비스한다. 다른 엔진은 계속 서비스한다.
처리 중에는 서비스 제어 버튼을 비활성화하고 완료·오류 결과를 표시한다. 포트 충돌로 시작에 실패하면 원인을 해소한 뒤 다시 시작할 수 있다.

| 제어 API | 동작 |
| --- | --- |
| `GET /test/services` | 실행 중인 추가 서버의 포트 목록(기존 API 유지) |
| `GET /test/service-engines` | 중지·오류·비활성 상태를 포함한 엔진 상태와 바인딩 정보 |
| `POST /test/services/netty/start` 또는 `/stop` | Netty 시작 또는 중지 |
| `POST /test/services/response/start` 또는 `/stop` | response 전체 바인딩 시작 또는 중지 |

POST는 `Content-Type: application/json`으로 호출한다. 브라우저에서 Origin을 보내면 콘솔과 동일 출처여야 한다.
지원하지 않는 엔진·작업은 400, 다른 출처는 403, 설정 비활성화·기동/중지 실패는 409다.
엔진 상태는 `RUNNING`, `STOPPED`, `STARTING`, `STOPPING`, `ERROR`, `DISABLED`이며 중지 상태에서도 마지막 바인딩 정보를 표시한다.
`enabled: false`는 실행 중 제어로 해제할 수 없으며 설정 수정 후 앱을 다시 시작해야 한다.

```powershell
curl.exe -X POST -H "Content-Type: application/json" --data "{}" http://localhost:8080/test/services/netty/stop
curl.exe -X POST -H "Content-Type: application/json" --data "{}" http://localhost:8080/test/services/netty/start
```
다른 포트에 대한 브라우저 CORS 허용이나 요청 프록시는 추가하지 않는다. 추가 서버의 action은 아래와 같이 직접 호출한다.

```powershell
curl.exe --http1.1 -i -H "x-response-action: ok" http://127.0.0.1:28080/
curl.exe --http1.1 -i -X POST -H "x-response-action: copy-and-send" --data-binary "hello" http://127.0.0.1:28080/
curl.exe --http1.1 -i -H "x-response-action: status" -H "x-status: 418" http://127.0.0.1:28080/
curl.exe --http1.1 -i -H "x-response-action: error-500" http://127.0.0.1:28080/
curl.exe --http1.1 -v -H "x-response-action: delay-close" -H "x-delay-amount: 1000" http://127.0.0.1:28080/
curl.exe --http1.1 -i http://127.0.0.1:28081/
# wait/slow는 응답이 없으므로 --max-time으로 클라이언트 대기 시간을 제한한다.
curl.exe --http1.1 --max-time 2 --data-binary "hello" http://127.0.0.1:28082/
```

Netty의 `default`, `ok`, `copy-and-send`, `error-500`, `status`, `close`, `fake-close`, `delay-close` action을 원래 구현 그대로 사용한다.
`close`와 `delay-close`는 최종 HTTP 응답 없이 연결을 닫으므로 클라이언트의 빈 응답 오류가 의도된 결과다.
응답 서버는 한 연결에서 설정된 응답을 한 번 전송하고 닫는다. wait/slow는 EOF, read timeout 또는 앱 종료까지 응답하지 않는다.

### Netty 설정

기본 파일은 `src/main/resources/netty-mock.yml`이며 원래 Netty 모듈의 `server`, `mock` 스키마와 설정 검증을 그대로 사용한다.
아래 Spring 설정으로 외부 Netty YAML을 지정할 수 있다. Netty 설정 파일에는 Spring `application.yml`의 다른 섹션을 넣지 않는다.

```yaml
mock:
  services:
    netty:
      enabled: true
      config: file:./netty-custom.yml
      arguments:
        - --server.worker-threads=4
        - --server.max-connections=200
```

`netty-custom.yml` 예:

```yaml
server:
  host: 127.0.0.1
  port: 28080
  worker-threads: 2
  max-content-length: 1048576
  request-timeout-ms: 30000
mock:
  header-name: x-response-action
  default-action: default
  scan-packages:
    - com.inzent.apim.utilities.netty.http.mockserver.processor
```

`arguments`는 Netty ConfigLoader의 `--key=value` scalar override이며 지정한 YAML보다 우선한다. `--config` 대신 Spring의 `config` 속성으로 파일을 지정한다.
외부 YAML의 누락 값은 원본 Netty 코드 기본값을 사용하므로, 포트 충돌을 피하려면 `server.port`를 명시한다(원본 기본값은 8080).
기본 내장 YAML은 `${NETTY_MOCK_HOST:127.0.0.1}`, `${NETTY_MOCK_PORT:28080}`를 사용한다. Spring HTTPS 포트 환경변수와 분리되어 있다.
내장 YAML 수정 없이 포트를 바꾸려면 `NETTY_MOCK_PORT=29080` 또는 `--mock.services.netty.arguments[0]=--server.port=29080`을 사용할 수 있다.
사용자 processor는 JAR에 포함하고 `mock.scan-packages`에 패키지를 추가한다. Spring의 annotation scanner를 사용하므로 실행 JAR 내부 중첩 라이브러리에서도 탐색한다.
전체 옵션은 [Netty 서버 사용법](../netty-http-mock-server/README.md)을 참고한다.

### HTTP mock response 설정

`application.yml` 또는 외부 Spring 설정에서 `mock.services.response`를 지정한다. `bindings`는 Spring 리스트 설정이므로 외부 설정으로 덮어쓸 때 유지할 바인딩도 모두 나열한다.

```yaml
mock:
  services:
    response:
      enabled: true
      max-clients: 64
      shutdown-timeout: 5s
      bindings:
        - name: custom-reply
          scenario: REPLY
          host: 127.0.0.1
          port: 28081
          delay: 250ms
          options:
            reuse-address: true
            backlog: 50
            server-receive-buffer-size: 8192
            receive-buffer-size: 8192
            send-buffer-size: 8192
            linger-seconds: -1
            keep-alive: false
            tcp-no-delay: true
            read-timeout-millis: 30000
            read-chunk-size: 1024
            read-interval: 100ms
            response-timeout: 10s
          reply:
            status: 201
            content-type: application/json; charset=UTF-8
            body: '{"created":true}'
            max-line-bytes: 8192
            max-header-bytes: 65536
            max-content-bytes: 16777216
        - name: delayed-close
          scenario: CLOSE
          host: 127.0.0.1
          port: 28085
          delay: 2s
        - name: payload-sequence
          scenario: PAYLOAD_SEQUENCE
          host: 127.0.0.1
          port: 28084
          options:
            read-timeout-millis: 30000
          payloads:
            - content-type: APPLICATION_JSON
              content-length: 128
              block-size: 32
            - content-type: APPLICATION_OCTET_STREAM
              content-encoding: GZIP
              content-length: 256
              chunked: true
```

`scenario`는 `REPLY`, `CLOSE`, `WAIT_FOR_CLIENT_DISCONNECT`, `SLOW_READ`, `PAYLOAD_SEQUENCE` 중 하나다. 이름은 비어 있지 않아야 하며 중복할 수 없다.
`delay`는 REPLY와 PAYLOAD_SEQUENCE의 요청 수신 후 응답 전 지연 또는 CLOSE의 연결 종료 전 지연이다. SLOW_READ의 읽기 간격은 `options.read-interval`로 설정한다.
REPLY와 PAYLOAD_SEQUENCE는 완전한 HTTP 요청을 받은 뒤 응답한다. 두 타입의 요청 파서 한도는 `reply.max-*`로 설정한다.
포트는 response 모듈에서 0~65535이며 0은 OS가 배정한다. 실제 주소는 `/test/services`에서 확인한다. Netty 포트는 1~65535다.
`max-clients`는 모든 response 바인딩이 공유하는 최대 연결 수다. 소켓 옵션의 기본값·범위와 종료 계약은 [response 서버 사용법](response-README.md)을 따른다.

PAYLOAD_SEQUENCE는 시작할 때 비어 있지 않은 `payloads` 목록의 각 항목으로 응답 본문을 생성한다. 요청마다 바인딩별 다음 항목을 선택해 HTTP 200으로 한 번 응답하고 연결을 닫는다. 마지막 항목 다음에는 첫 항목으로 돌아간다. 동시 요청은 서버가 순번을 배정한 순서대로 항목을 소비하며 응답 완료 순서는 달라질 수 있다. 미완료 요청은 항목을 소비하지 않는다. Response 엔진을 다시 시작하면 첫 항목부터 응답한다.

항목별 기본값은 `chunked: false`, `content-type: APPLICATION_OCTET_STREAM`, `content-encoding: IDENTITY`, `content-length: 0`, `block-size: 128`이다. `content-length`는 압축 전 바이트 수다. 고정 길이 전송은 인코딩된 바이트 수를 Content-Length에 쓰고, 청크 전송은 Transfer-Encoding을 사용한다. 바인딩별 목록의 압축 전 합계와 인코딩 후 합계는 각각 최대 16 MiB다. 생성 설정이 잘못되면 Response 엔진 시작이 실패한다. 지원 타입·인코딩과 길이 규칙은 [Payload Generator](../http-payload-generator/README.md#api)를 참고한다.

```powershell
# 내장 예제는 JSON → gzip octet-stream → JSON 순서로 응답한다.
1..3 | ForEach-Object { curl.exe --http1.1 -sS -D - -o NUL http://127.0.0.1:28084/ }
```

사용자 정의 `MockScenario`에서 `context.forceClose()`를 호출하면 현재 클라이언트 소켓을 즉시 닫는다. 연결만 종료하고 시나리오 코드는 계속 실행되므로, 시나리오도 끝내려면 호출 후 `return`한다. [연결 종료 예제](response-README.md#클라이언트-연결-강제-종료)

`context.send(byte[])`는 현재 연결에 배열의 바이트를 그대로 전송한다. 전송 후 같은 연결에서 읽거나 다시 전송할 수 있다. [바이트 전송 예제](response-README.md#클라이언트에-바이트-전송)

각 엔진을 끄려면 `--mock.services.netty.enabled=false`, `--mock.services.response.enabled=false`를 사용한다. 환경변수는 `NETTY_MOCK_ENABLED`, `RESPONSE_MOCK_ENABLED`다.
기본 response 포트 환경변수는 `RESPONSE_MOCK_PORT`, `RESPONSE_WAIT_PORT`, `RESPONSE_SLOW_PORT`, `RESPONSE_PAYLOAD_SEQUENCE_PORT`이며 바인딩 주소는 `RESPONSE_MOCK_HOST`다.
프로세스 종료 시 열린 연결·예약·스레드를 함께 정리한다. 한 엔진이나 Spring 포트의 기동이 실패하면 앱 기동을 실패시키고 이미 시작한 엔진도 정리한다.
새 서비스 추가나 Spring 설정 변경은 앱 재시작이 필요하다. Netty는 콘솔에서 중지 후 다시 시작할 때 지정된 외부 Netty YAML을 다시 읽는다.

## 서버리소스에서 Hazelcast 객체 조회

1. HTTP 또는 HTTPS 콘솔 상단의 **서버리소스** 탭을 연다.
2. 클러스터 이름, 멤버 주소, 연결 제한시간을 입력한다. 기본 예시는 `dev`, `127.0.0.1:5701`, 5초다. 주소는 `host:port` 또는 `[IPv6]:port` 형식으로 입력한다. 주소를 여러 개 입력할 때는 줄바꿈이나 쉼표로 구분한다. 주소는 최대 8개, 연결 제한시간은 1~15초다.
3. **Connect**를 누르면 객체 이름과 Hazelcast 서비스 이름이 그리드에 표시된다. 목록을 다시 조회하려면 **Connect**를 다시 누른다.

Hazelcast TCP 연결은 Spring 서버에서 생성하므로 멤버 주소는 Spring 서버에서 접속할 수 있어야 한다. 조회가 끝나면 해당 클라이언트 연결을 닫는다. 목록은 Hazelcast가 반환한 생성된 분산 객체의 메타데이터를 보여 주며, Map 값이나 Queue 데이터를 읽지 않는다.

### 분산 객체 상세

그리드에서 객체 이름을 클릭하면 상세 팝업이 열린다. 팝업은 현재 목록을 조회할 때 사용한 연결 설정을 사용한다. 다른 클러스터로 전환하려면 설정을 바꾼 뒤 **Connect**를 누른다.

| 객체 유형 | 상세 기능 |
| --- | --- |
| Map | 키를 입력하고 **키 검색**을 눌러 값을 확인한다. **값 저장**은 입력한 키와 값을 등록하며, 같은 키가 있으면 값을 덮어쓴다. 키와 값은 문자열이며 빈 값도 저장할 수 있다. |
| Queue | 전체 건수와 FIFO 순서의 맨 앞 최대 10개를 표시한다. 1,000건을 초과하면 첫 항목만 표시한다. 항목을 꺼내지 않으며 **새로 고침**으로 다시 읽을 수 있다. |
| Topic | 메시지를 입력하고 **Publish**를 눌러 문자열을 발행한다. |
| 기타 | 객체 이름과 서비스 이름을 확인한다. |

Map 값과 Queue 항목은 항목당 최대 8,192자의 텍스트 미리 보기로 표시한다. 바이너리 값은 16진수로 표시한다. Queue 건수와 샘플은 별도 시점에 읽으므로 다른 클라이언트가 Queue를 변경하는 동안에는 차이가 날 수 있다.

## TLS 인증서 구성

생성된 인증서를 포함하므로 빌드 후 바로 HTTPS로 실행된다.

- 키 저장소: `src/main/resources/tls/localhost.p12` (PKCS12, alias `localhost`)
- 공개 인증서: `src/main/resources/tls/localhost.crt` (PEM)
- 로컬 mock 전용 저장소 비밀번호: `local-mock-changeit`
- RSA 3072 / SHA256withRSA, SAN: `localhost`, `127.0.0.1`, `::1`, 유효기간 3650일

개인키와 알려진 비밀번호는 로컬 mock 실행을 위해 배포물에 포함한다. 운영용 인증서로 사용하지 않는다.
curl 예제는 `--cacert`로 이 공개 인증서만 신뢰한다. 간단한 수동 테스트에서는 `-k`로 인증서 검증을 생략할 수도 있다.

인증서를 다시 생성하려면 기존 `localhost.p12`, `localhost.crt`를 백업하여 다른 위치로 옮긴 뒤 JDK의 keytool로 생성하고 재빌드한다.

```powershell
./scripts/New-LocalCertificate.ps1
mvn clean package
```

외부 인증서는 `SSL_KEY_STORE`(예: `file:C:/certs/server.p12`), `SSL_KEY_STORE_PASSWORD`, `SSL_KEY_ALIAS` 환경변수로 지정한다.
재생성 스크립트의 `-Password`를 변경한 경우 실행 시 `SSL_KEY_STORE_PASSWORD`도 맞춘다.
기본 테스트는 포함된 공개 인증서만 신뢰하며 호스트명 및 인증서 유효성 검증을 유지한다.

SSL 및 HTTP/2 설정은 [Spring Boot 공식 문서](https://docs.spring.io/spring-boot/3.5/how-to/webserver.html)를 따른다.

## 브라우저 테스트 콘솔

- HTTP: [http://localhost:8080/](http://localhost:8080/)
- HTTPS: [https://localhost:8443/](https://localhost:8443/)

상단의 HTTP/HTTPS 콘솔 링크로 각각 새 탭을 열 수 있다. 설정한 포트가 기본값과 달라도 실제 커넥터 포트(`/test/config`)를 자동 조회한다.
HTTPS는 처음 접속할 때 self-signed 인증서 경고를 수락해야 한다.

1. **REST**: 메서드·쿼리·JSON 형식 헤더·본문을 입력한 뒤 요청을 전송한다. 상태 코드, 응답 헤더, 본문, 경과 시간과 브라우저 전송 프로토콜을 표시한다. GET은 본문 입력을 비활성화하며 일부 요청 헤더는 브라우저가 제한한다.
2. **HTTP/2**: HTTPS 콘솔에서 Ping을 보내 ACK와 서버 `protocol`을 확인한다. HTTP 콘솔에서는 버튼을 비활성화한다.
3. **SSE**: 스트림 시작 후 `time` 이벤트와 수신 수를 확인한다. 10회 수신하면 연결을 닫아 자동 재연결을 방지하며 중간에 중지할 수도 있다.
4. **WebSocket**: HTTP 페이지는 WS, HTTPS 페이지는 WSS로 연결한다. 메시지 10개와 서버 종료 코드 1000을 확인하거나 수동으로 종료한다.

모든 테스트 호출은 현재 페이지와 같은 출처를 사용한다. HTTP와 HTTPS를 한 탭에서 교차 호출하지 않으므로 별도의 CORS 허용이나 혼합 콘텐츠 예외가 필요 없다.
브라우저 fetch는 HTTP 버전을 강제할 수 없다. HTTPS REST가 HTTP/2로 협상되면 기존 API 제한에 따라 505가 표시되며, HTTP/1.1 REST 성공 테스트는 HTTP 콘솔을 사용한다.
HTTP/2 Ping의 응답 `protocol`과 `nextHopProtocol` 표시로 실제 협상을 확인할 수 있다. 브라우저가 Resource Timing 정보를 제공하지 않으면 `브라우저 미제공`으로 표시한다.
SSE와 WebSocket의 연결 제한 시간은 15초이며 페이지 이동 시 연결을 정리한다.

## Payload 동시·반복 요청 실행

`POST /api/execute-mock-request`에 JSON을 보내면 같은 HTTP 연결에서 `text/event-stream`으로 실행 결과를 받는다.
요청 처리는 백그라운드에서 수행한다. **각 thread가 매 반복마다 payload 배열의 모든 조합**을 순차 실행한다.
조합 수는 `chunked.length × contentType.length × contentEncoding.length × contentLength.length × blockSize.length`이며, 총 요청 수는 `threadCount × loopCount × 조합 수`다.
5개 payload 필드는 값이 하나여도 배열로 보낸다. 빈 배열·null·null 요소·단일 값 입력은 400 오류다. 입력 순서를 유지하고 중복 값도 별도 항목으로 수행한다.
조합은 chunked → contentType → contentEncoding → contentLength → blockSize 순으로 중첩되며 blockSize가 가장 먼저 바뀐다. 각 스레드/반복에서 같은 순서로 실행하되 결과는 완료 순서로 전달한다.
대상 endpoint에는 HTTP/1.1 POST로 본문을 전송한다. redirect를 자동 추적하지 않으며 3xx도 해당 요청의 응답으로 수집한다.

`execution.json` 예:

```json
{
  "threadCount": 2,
  "loopCount": 3,
  "endpointUrl": "http://127.0.0.1:28080/",
  "chunked": [true, false],
  "contentType": ["TEXT_PLAIN", "APPLICATION_JSON"],
  "contentEncoding": ["IDENTITY", "GZIP"],
  "contentLength": [4096, 8192],
  "blockSize": [128, 256],
  "headers": {"x-response-action": "copy-and-send"}
}
```

위 예제는 32개 조합을 각 스레드가 3번씩 실행하므로 총 `2 × 3 × 32 = 192`건을 전송한다.

```powershell
curl.exe --http1.1 -N -H "Content-Type: application/json" -H "Accept: text/event-stream" --data-binary "@execution.json" http://localhost:8080/api/execute-mock-request
```

| 필드 | 의미 |
| --- | --- |
| `threadCount` | 작업별 동시 실행 worker 수. 기본 허용 범위 1~16 |
| `loopCount` | 각 worker가 전체 조합을 실행하는 반복 횟수. 양수이며 조합 수까지 곱한 총 횟수는 기본 최대 100000 |
| `endpointUrl` | 절대 HTTP/HTTPS URL. URL user info와 fragment는 허용하지 않음 |
| `chunked` | boolean 배열. true면 HTTP/1.1 chunked, false면 실제 인코딩 결과의 Content-Length 사용 |
| `contentType` | enum 배열: `TEXT_PLAIN`, `APPLICATION_JSON`, `APPLICATION_XML`, `TEXT_HTML`, `APPLICATION_FORM_URLENCODED`, `APPLICATION_OCTET_STREAM` |
| `contentEncoding` | enum 배열: `IDENTITY`, `GZIP`, `DEFLATE`, `BR`, `ZSTD`, `SNAPPY` |
| `contentLength` | 압축 전 원문 byte 수(long) 배열. 기본 허용 최대 1 GiB. 0은 빈 원문이며 각 양수는 선택한 모든 타입의 최소 길이를 충족해야 함 |
| `blockSize` | dummy value의 최대 길이(long) 배열, 각 값은 양수. HTTP 청크 크기가 아님 |
| `headers` | 선택 추가 헤더 객체. 최대 32개, 문자열 값. Host·Connection·Expect·Upgrade·Content-Type/Encoding/Length·Transfer-Encoding은 생성기/클라이언트가 관리하므로 직접 지정할 수 없음 |

모든 조합을 실행 전에 검증한다. 잘못된 조합이 하나라도 있거나 총 요청 수 제한/long 범위를 초과하면 요청을 전송하지 않고 400 오류를 반환한다. 조합 전체를 메모리에 생성하지 않고 실행 시 인덱스로 선택한다.

`started` 이벤트는 jobId·설정한 스레드/반복 수·조합 수(`combinationCount`)·총 요청 수를 알린다.
`response` 이벤트는 완료 순서로 전송되며 JSON에는 `endpointUrl`과 HTTP 상태 코드 `status`만 담는다. HTTP 응답을 받지 못한 연결 실패·timeout 등의 경우 `status`는 null이다. 응답 헤더·본문·조합 정보·요청 번호·개별 오류 정보는 전송하지 않는다. 오류가 난 요청도 한 건의 결과로 집계하고 다음 조합/반복을 계속 수행한다.

```text
event:started
data:{"jobId":"...","threadCount":2,"loopCount":3,"combinationCount":32,"totalCount":192,...}

event:response
data:{"endpointUrl":"http://127.0.0.1:28080/","status":200}

event:summary
data:{"jobId":"...","totalCount":192,"completedCount":192,"successCount":192,"failureCount":0,"httpStatusCounts":{"200":192},...}

```

대상 응답의 본문은 끝까지 읽어 수신 바이트·성공 여부·시간 통계에 반영하지만 SSE로 전송하지 않는다. 압축된 응답도 원본 byte 기준으로 집계한다. HTTP 상태 코드를 받은 뒤 본문 수신이 실패하면 개별 이벤트에는 수신한 status를 유지하고, 최종 summary의 failureCount/errorCounts에 실패를 반영한다.

마지막 `summary`를 전송한 후 SSE를 종료한다.

- `totalCount`: 계획한 총 횟수, `attemptedCount`: 시작한 횟수, `completedCount`: 결과를 수집한 횟수, `deliveredCount`: SSE로 전송한 응답 이벤트 수.
- `successCount`: 오류 없이 응답을 끝까지 받은 2xx, `failureCount`: 그 외 완료 건수. 2xx라도 본문 수신 timeout이면 실패다.
- `remainingCount`, `cancelled`, `cancellationReason`: 전체 작업 timeout 등으로 남은 작업과 취소 여부.
- `httpStatusCounts`, `errorCounts`: 실제 받은 상태 코드와 네트워크·codec·timeout 오류 분류별 건수.
- `responseSummaries`는 전송하지 않는다. 응답 본문 샘플도 summary에 포함하지 않는다.
- `ungroupedResponseCount`는 내부 응답 구분 키 추적 한도 초과 건수다. 기존 통계 호환을 위해 유지하며 상태/성공/실패 총계에서는 누락하지 않는다.
- 전체 수신 바이트 및 전체 경과 시간, 요청별 최소·최대·평균 응답 시간을 제공한다.

브라우저 콘솔의 **Payload 동시·반복 요청**에서 같은 JSON을 편집하고 실행·중지할 수 있다. 결과 로그는 최근 40개 이벤트만 표시한다.
POST SSE이므로 브라우저에서는 EventSource 대신 `fetch` 응답 스트림을 읽는다. HTTP/1.1 API 정책상 브라우저 실행 버튼은 HTTP 콘솔에서 제공한다.
HTTPS API를 직접 호출하려면 인증서를 신뢰하는 HTTP/1.1 클라이언트를 사용한다. 대상 HTTPS endpoint의 인증서는 서버 JVM에서 신뢰해야 하며 호스트명 검증도 유지한다.
로컬 self-signed 대상 호출이 필요하면 서버 JVM을 시작할 때 해당 공개 인증서를 포함한 `javax.net.ssl.trustStore`를 지정한다. 인증서 검증을 끄는 옵션은 제공하지 않는다.

### 실행 제한·timeout·취소

설정은 `application.yml`의 `mock.execution`에 둔다.

```yaml
mock:
  execution:
    max-thread-count: 16
    max-concurrent-jobs: 4
    max-total-requests: 100000
    max-content-length: 1073741824
    response-preview-bytes: 65536
    event-queue-capacity: 64
    max-summary-groups: 256
    connect-timeout: 5s
    request-timeout: 10s
    job-timeout: 15m
    heartbeat-interval: 2s
```

동시 작업을 초과하면 429 JSON 오류, 잘못된 요청은 400, 실행기 종료 중에는 503을 반환한다.
request-timeout은 해당 시도의 payload 생성부터 응답 본문 수신까지 적용한다. timeout은 요청 실패로 수집하고 다음 반복을 계속한다.
job-timeout은 전체 작업을 취소하고 연결이 유효하면 부분 수행 summary를 보낸다. SSE 컨테이너 timeout에는 송신 정리를 위한 추가 30초 여유가 있다.
SSE 클라이언트는 계속 스트림을 읽어야 한다. 느린 클라이언트에는 유한 결과 큐로 backpressure를 적용하며, 연결이 막혀 있으면 송신/연결 정리가 끝날 때까지 동시 작업 슬롯을 유지한다.
클라이언트 종료는 heartbeat 또는 전송 오류로 감지해 worker·진행 중 HTTP 교환·압축 생성을 취소한다. 클라이언트가 연결을 닫으면 마지막 summary는 받을 수 없다.
정상/오류/취소 후 작업을 보관하지 않으며 결과 영속화·재연결 replay 기능은 없다.

## 엔드포인트 목록

| 경로 | 메서드/프로토콜 | 응답 |
| --- | --- | --- |
| `/api/echo` | GET, POST, PUT, DELETE / HTTP 또는 HTTPS의 HTTP/1.1 | 요청 메타데이터와 다중 헤더 JSON |
| `/http2/ping` | GET / HTTPS의 HTTP/2 전용 | `ack: true`, 프로토콜, 서버 시각 JSON |
| `/sse/call` | GET / HTTP의 HTTP/1.1, HTTPS의 HTTP/1.1 또는 HTTP/2 | `time` 이벤트 10회 후 스트림 완료 |
| `/ws/call` | WS 또는 WSS / HTTP/1.1 Upgrade | 시각 JSON 10회 후 close code 1000 |

HTTP 8080에서는 `/api/*`, `/sse/*`, `/ws/*`를 호출할 수 있다. `/http2/*`는 HTTPS 8443에서만 처리한다.
HTTP 커넥터는 HTTP/1.1 전용이며 h2c Upgrade를 제공하지 않는다. HTTP 요청은 HTTPS로 자동 리다이렉트하지 않는다.

```powershell
curl.exe --http1.1 -H "X-Test: hello" http://localhost:8080/api/echo
curl.exe --http1.1 -N http://localhost:8080/sse/call
# HTTP의 /http2/*는 403 응답
curl.exe -i http://localhost:8080/http2/ping
```

SSE/WS 첫 메시지는 연결 약 1초 후, 이후 1초 간격으로 10회 전송한다. 서버 시각은 UTC ISO-8601이다.
순번은 연결마다 1부터 시작한다. 오류/종료/타임아웃이 발생하면 해당 타이머를 취소한다.

### REST echo

Windows PowerShell에서는 `curl` 별칭 대신 `curl.exe`를 사용한다.

```powershell
curl.exe --cacert src/main/resources/tls/localhost.crt --http1.1 -H "X-Test: hello" "https://localhost:8443/api/echo?name=test"
curl.exe --cacert src/main/resources/tls/localhost.crt --http1.1 -X POST -H "Content-Type: text/plain" --data "hello" https://localhost:8443/api/echo
curl.exe --cacert src/main/resources/tls/localhost.crt --http1.1 -X PUT -H "X-Test: update" https://localhost:8443/api/echo
curl.exe --cacert src/main/resources/tls/localhost.crt --http1.1 -X DELETE https://localhost:8443/api/echo
```

```json
{"method":"GET","uri":"/api/echo","query":"name=test","protocol":"HTTP/1.1","headers":{"host":["localhost:8443"],"x-test":["hello"]}}
```

헤더 이름은 소문자로 정규화하고 중복값은 배열에 보존한다. 쿼리가 없으면 `query`는 `null`이다.
요청 본문은 반사하지 않는다. `Authorization`, `Cookie`를 포함한 모든 수신 헤더가 응답에 표시되므로 로컬 mock 용도로 사용한다.

### HTTP/2 ping

HTTP/2 지원 curl 빌드가 필요하다(`curl.exe -V`의 Features에 HTTP2 확인).

```powershell
# TLS ALPN으로 HTTP/2(h2) 협상
curl.exe --cacert src/main/resources/tls/localhost.crt -v --http2 https://localhost:8443/http2/ping
```

```json
{"ack":true,"protocol":"HTTP/2.0","serverTime":"2026-11-09T05:00:00Z"}
```

HTTP/2는 연결 단위로 협상되므로 URL 방문만으로 업그레이드되지 않는다. 클라이언트가 TLS ALPN으로 h2를 협상해야 한다.
HTTP 8080의 `/http2/*` 접근은 `403 Forbidden`이다. HTTPS 8443의 `/http2/*`에 HTTP/1.1로 접근하거나 `/api/*`에 HTTP/2로 접근하면 `505 HTTP Version Not Supported`를 반환한다.
ACK는 애플리케이션 상태 확인 응답이며 HTTP/2 PING 프레임 ACK와 구분한다.
브라우저에서 HTTPS에 접근할 때는 self-signed 인증서를 신뢰하거나 인증서 경고를 수락한다.

### SSE

```powershell
curl.exe --cacert src/main/resources/tls/localhost.crt --http1.1 -N https://localhost:8443/sse/call
```

```text
id:1
event:time
data:{"sequence":1,"serverTime":"2026-11-09T05:00:01Z"}

```

브라우저에서 같은 출처로 실행한다. EventSource는 서버가 스트림을 완료하면 재연결하므로 10번째 이벤트 수신 시 클라이언트도 닫는다.

```javascript
const source = new EventSource('/sse/call');
source.addEventListener('time', event => {
  const data = JSON.parse(event.data);
  console.log(data);
  if (data.sequence === 10) source.close();
});
source.onerror = () => source.close();
```

### WebSocket

`https://localhost:8443`과 같은 출처의 브라우저 개발자 콘솔에서 실행한다. 외부 도구는 Origin을 생략하거나 서버와 같은 Origin을 사용한다.

```javascript
const socket = new WebSocket('wss://localhost:8443/ws/call');
socket.onmessage = event => console.log(JSON.parse(event.data));
socket.onclose = event => console.log('closed', event.code); // 정상 완료: 1000
socket.onerror = event => console.error(event);
```

HTTP 페이지에서는 `new WebSocket('ws://localhost:8080/ws/call')`로 연결한다.
Origin을 보내는 클라이언트는 연결 대상과 같은 스킴·호스트·포트의 Origin을 사용한다.
브라우저 SSE도 페이지와 같은 출처의 `/sse/call`을 사용하면 HTTP와 HTTPS에서 모두 동작한다.

수신 예: `{"sequence":1,"serverTime":"2026-11-09T05:00:01Z"}`.
연결만 하면 송신을 시작한다. 클라이언트 텍스트 메시지에 대한 echo 기능은 없다.
WebSocket은 표준 HTTP/1.1 Upgrade를 사용하며 HTTP/2 확장 CONNECT(RFC 8441)는 구현하지 않는다.

구성 및 설계는 [project.md](project.md)를 참고한다.
