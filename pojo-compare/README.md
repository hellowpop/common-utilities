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
Customer merged = diff.merge();
```

- `getDiff(String)`과 `iterateDiffs`는 현재 컨텍스트의 변경 필드를 조회한다. 같은 이름을 하위 클래스에서 재선언한 경우 이름 조회는 가장 가까운 선언을 사용하고, `getDiff(Field)`로 상위 클래스의 선언을 지정할 수 있다.
- `PojoDiffField`에서 선언 필드, 원본 값, 대조 값, 비교 결과 및 소속 컨텍스트를 조회한다. 양쪽 하위 POJO의 런타임 클래스가 같으면 `getChildContext()`로 내부 변경을 탐색하고, 하위 컨텍스트에서 `getParentContext()`로 부모에 접근한다.
- `preflight()`는 원본에 쓰지 않고 새 결과 인스턴스를 생성한다. `merge()`는 현재 컨텍스트의 변경 필드를 원본에 적용하고 원본 인스턴스를 반환한다. 변경된 하위 POJO는 새 인스턴스로 교체된다. 외부에서 기존 하위 POJO를 참조하고 있다면 그 참조는 이전 값을 유지한다.

## 모델과 값의 처리

- 루트는 동일한 런타임 클래스의 non-null POJO여야 한다. 상속된 필드와 private 필드를 비교하며 static, transient, synthetic 필드는 제외한다. 새 결과 인스턴스의 transient 필드는 생성 직후의 값을 유지한다.
- `null` 전환과 하위 POJO의 런타임 클래스 변경은 해당 필드 전체의 교체로 처리한다. 대조군의 `null`은 병합 결과에도 반영된다.
- 결과로 생성하는 POJO는 접근 가능한 인자 없는 생성자와 쓰기 가능한 필드가 필요하다. Java 모듈 경계를 사용하는 경우 모델 패키지를 리플렉션에 개방해야 한다. 비교는 `final` 필드도 읽을 수 있으며, 결과 생성 또는 병합에 `final` 필드 쓰기가 필요하면 예외가 발생한다.
- 배열은 위치별로 비교하고 결과 생성 시 중첩 배열까지 복사한다. 배열의 비배열 요소는 값의 `equals`로 비교하며 참조를 유지한다. 컬렉션, 맵, 레코드와 JDK 값 타입도 `equals`로 비교하고 기존 참조를 사용한다.
- 비교하거나 복사하는 POJO 필드 경로의 순환 참조는 `IllegalArgumentException`을 발생시킨다. 컨텍스트는 비교 시점의 값과 참조를 보관하므로 사용 중에 입력을 변경했다면 새 컨텍스트로 다시 비교한다.

## JSON과 XML 내보내기

```java
String json = diff.toJson();
String xml = diff.toXml();
```

두 형식 모두 모델 타입, 변경 필드명, 필드 선언 클래스와 타입을 기록한다. 하위 비교 결과는 `fields` 아래에 담기며, 하위 결과가 없는 변경 필드는 `sourceValue`와 `targetValue`를 제공한다.

JSON의 값은 JSON 타입을 유지한다. XML은 `<diff valueEncoding="json">` 아래 각 값 요소의 본문에 JSON 텍스트를 담는다. 이 형식은 맵의 임의 키와 다차원 배열의 구조를 유지한다. 리프의 실제 `null` 값은 XML에서 `xsi:nil="true"`로 표시한다.

내보내기 값에는 Jackson 기본 매퍼가 직렬화할 수 있는 타입을 사용한다. 별도 Jackson 모듈이 필요한 `LocalDate`, `Optional` 등의 값 또는 순환하는 값 그래프를 출력하면 `JsonProcessingException`이 발생할 수 있다.
