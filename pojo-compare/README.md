# POJO Compare

`com.inzent.apim.utilities:pojo-compare:1.0.0-SNAPSHOT`은 Java 17에서 두 POJO의 필드를 비교하고 변경 내용을 조회, 내보내기 또는 병합하는 Maven 라이브러리다.

## 빌드

```powershell
mvn -f pojo-compare/pom.xml clean verify "-DskipTests=false"
mvn -f pojo-compare/pom.xml install
```

기본 `install`은 테스트를 실행하지 않는다. `package`는 일반 JAR과 소스 JAR을 생성하며, 두 JAR의 `META-INF/docs/pojo-compare/`에 모듈 루트 Markdown을 담는다.

## 비교 및 병합

```java
import com.inzent.apim.utilities.pojocompare.PojoDiffContext;
import com.inzent.apim.utilities.pojocompare.PojoDiffField;

PojoDiffContext<Customer> diff = new PojoDiffContext<>(original, candidate);

diff.iterateDiffs(field -> System.out.println(field.getField().getName()));
diff.getDiff("address")
    .flatMap(PojoDiffField::getChildContext)
    .flatMap(addressDiff -> addressDiff.getDiff("zipCode"))
    .ifPresent(zip -> System.out.println(zip.getTargetValue()));

Customer preview = diff.preflight();
Customer appliedChanges = diff.merge();
```

- `getDiff(String)`과 `iterateDiffs`는 현재 컨텍스트의 변경 필드를 조회한다. 같은 이름을 하위 클래스에서 재선언한 경우 이름 조회는 가장 가까운 선언을 사용하고, `getDiff(Field)`로 상위 클래스의 선언을 지정할 수 있다.
- `PojoDiffField`에서 선언 필드, 원본 값, 대조 값, 비교 결과 및 소속 컨텍스트를 조회한다. `getCompareResult()`는 `com.inzent.apim.utilities.pojocompare.CompareResult`를 반환한다. 양쪽 하위 POJO의 런타임 클래스가 같으면 `getChildContext()`로 내부 변경을 탐색하고, 하위 컨텍스트에서 `getParentContext()`로 부모에 접근한다.
- `preflight()`와 `merge()`는 변경된 필드만 채운 새 인스턴스를 각각 반환한다. 같은 클래스의 하위 POJO에 변경이 있으면 해당 클래스로 별도 인스턴스를 만들어 바뀐 필드만 채운다. 각 인스턴스에서 쓰지 않은 필드는 해당 클래스의 생성 직후 값을 유지한다.
- `preflight()`는 원본을 유지한다. `merge()`는 변경을 원본에 적용한다. 원본의 변경된 하위 POJO는 기존의 변경되지 않은 값까지 보존한 새 인스턴스로 교체된다. 외부에서 이전 하위 POJO를 참조하고 있다면 그 객체는 이전 값을 유지한다.

## 비교 타입 설정

```java
import java.util.Set;
import java.util.UUID;

import com.inzent.apim.utilities.pojocompare.PojoDiffConfiguration;
import com.inzent.apim.utilities.pojocompare.PojoDiffContext;

PojoDiffConfiguration configuration = new PojoDiffConfiguration(
    Set.of(UUID.class),              // 단일 값 타입
    Set.of(CustomerAddress.class));  // 구조체 타입

PojoDiffContext<Customer> diff = new PojoDiffContext<>(original, candidate, configuration);
```

- 생성자 인자 두 개를 사용하면 기본 설정이 적용된다. 기본 단일 값은 Java 기본형, 래퍼, `String`, enum 및 날짜·시간 타입(`java.time`의 날짜·시간·기간·시간대 값, `Date`, `Calendar`, `TimeZone`)이다.
- 명시 클래스 등록은 정확히 일치할 때 적용한다. 필드 선언 타입, 런타임 타입, 런타임 타입에 대한 predicate, 기본 규칙 순으로 확인한다. 같은 클래스를 두 집합에 동시에 등록하면 예외가 발생한다.
- 배열은 항상 컨테이너로 처리한다. `int[].class`나 `String[][].class`처럼 배열 클래스를 두 설정 집합 중 하나에 넣으면 `IllegalArgumentException`이 발생한다.
- 단일 값은 `equals()`로 비교하고 미리보기와 병합에서 값의 참조를 사용한다. 구조체는 같은 런타임 클래스의 값 사이에 하위 컨텍스트를 만들고, 결과 생성 시 구조체를 복사한다. 설정은 모든 하위 컨텍스트와 교체 구조체 복사에도 적용된다.
- 일반 애플리케이션 타입은 기본적으로 구조체로 비교한다. 리플렉션으로 읽을 수 있는 필드가 필요하므로 `UUID`처럼 기본 범위 밖의 JDK 값 타입은 단일 값으로 명시 등록하는 것이 일반적이다.

### 공유 설정, predicate와 캐시

```java
PojoDiffConfiguration sharedConfig = PojoDiffConfiguration.builder()
    .singleValueType(type -> type == UUID.class)
    .containerType(DomainContainer.class::isAssignableFrom)
    .structureType(Address.class::isAssignableFrom)
    .maximumCacheSize(128)
    .build();

PojoDiffContext<Customer> first = new PojoDiffContext<>(source, target, sharedConfig);
PojoDiffContext<Customer> second = new PojoDiffContext<>(otherSource, otherTarget, sharedConfig);
sharedConfig.clearCache();
```

- `singleValueType`, `containerType`, `structureType`에 `Predicate<Class<?>>`를 등록할 수 있다. 종류에 관계없이 먼저 등록한 일치 규칙을 사용한다. 배열은 항상 배열 비교 규칙을 적용한다. 사용자 지정 컨테이너는 `equals()`로 비교하며 결과에 기존 참조를 사용한다.
- 여러 컨텍스트에서 같은 설정을 사용하면 타입 판정 캐시를 공유한다. `defaults()`도 공유 인스턴스를 반환한다. predicate나 기본 규칙으로 판정한 런타임 클래스가 캐시 대상이다.
- 캐시 기본 상한은 256개다. `maximumCacheSize(0)`으로 캐시를 끄고, `getCachedTypeCount()`로 현재 항목 수를 확인한다. 상한에서 새 타입을 넣으면 마지막으로 사용한 순서가 가장 오래된 항목을 삭제한다.
- `clearCache()`는 해당 설정의 판정 결과를 비운다. 공유 설정의 predicate는 같은 타입에 대해 일관된 결과를 반환하고 여러 스레드에서 호출할 수 있어야 한다. 동일 타입의 첫 조회가 겹치면 predicate가 여러 번 호출될 수 있다.

## 모델과 값의 처리

- 루트는 동일한 런타임 클래스의 non-null POJO여야 한다. 상속된 필드와 private 필드를 비교하며 static, transient, synthetic 필드는 제외한다. 새 결과 인스턴스의 transient 필드는 생성 직후의 값을 유지한다.
- 대조군 값이 `null`인 필드는 원본 값에 관계없이 변경 목록과 내보내기에서 제외한다. 병합 시 해당 필드의 원본 값이나 참조를 유지한다. 대조군에 새 POJO가 있거나 하위 POJO의 런타임 클래스가 바뀌는 필드는 대조군 객체를 통째로 복사한다.
- 결과로 생성하는 POJO는 접근 가능한 인자 없는 생성자와 쓰기 가능한 필드가 필요하다. Java 모듈 경계를 사용하는 경우 모델 패키지를 리플렉션에 개방해야 한다. 비교는 `final` 필드도 읽을 수 있으며, 결과 생성 또는 병합에 `final` 필드 쓰기가 필요하면 예외가 발생한다.
- 배열은 위치별로 비교하고 결과 생성 시 중첩 배열까지 복사한다. 배열의 비배열 요소는 값의 `equals`로 비교하며 참조를 유지한다. 기본 설정에서 컬렉션과 맵은 컨테이너로 처리하며 `equals`로 비교하고 기존 참조를 사용한다.
- 비교하거나 복사하는 POJO 필드 경로의 순환 참조는 `IllegalArgumentException`을 발생시킨다. 컨텍스트는 비교 시점의 값과 참조를 보관하므로 사용 중에 입력을 변경했다면 새 컨텍스트로 다시 비교한다.

## JSON과 XML 내보내기

```java
String json = diff.toJson();
String xml = diff.toXml();
```

두 형식 모두 모델 타입, 변경 필드명, 필드 선언 클래스와 타입을 기록한다. 하위 비교 결과는 `fields` 아래에 담기며, 하위 결과가 없는 변경 필드는 `sourceValue`와 `targetValue`를 제공한다.

JSON의 값은 JSON 타입을 유지한다. XML은 `<diff valueEncoding="json">` 아래 각 값 요소의 본문에 JSON 텍스트를 담는다. 이 형식은 맵의 임의 키와 다차원 배열의 구조를 유지한다. 리프의 실제 `null` 값은 XML에서 `xsi:nil="true"`로 표시한다.

`LocalDate`, `Instant`, `Duration` 등 `java.time` 값은 문자열로 출력한다. 그 외 값에는 Jackson이 직렬화할 수 있는 타입을 사용한다. 별도 Jackson 모듈이 필요한 `Optional` 등이나 순환하는 값 그래프를 출력하면 `JsonProcessingException`이 발생할 수 있다.
