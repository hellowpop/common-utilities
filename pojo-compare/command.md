POJO bean compare / diff

# 개요
POJO object 의 구조를 비교하고 원본과 대조군을 비교하여 대조군에서 원본과 다른 값의 목록을 추출/머지 하는 기능

# 개발제한
- lombok 사용
- serialize export 에는 jackson 사용 ( json, xml manage )
- 이외의 구현은 pure java 기능을 통해 구현함.
- 추가 dependency 필요시 제안

# 개발 내역
## diff context
원본모델과 대조모델의 정보와 diff 가 발생한 field 및 값을 저장하고 맥락을 관리함
원본모델이 구조체 필드가 있을 경우 하위 매락도 같이 관리하고 부모가 있는 맥락은 parent context 정보에 접근할 수 있다
- constructor
  - PojoDiffContext<>(T source, T target)
- method
  - Optional<PojoDiffField> getDiff(String name);
  - Optional<PojoDiffField> getDiff(Field field);
    - 대상이 되는 모델에 정의된 field 기준 조회
  - void iterateDiffs(Consumer<PojoDiffField> consumer);
  - T preflight()
    - 원본 인스턴스는 유지하고, 대조군에서 변경된 필드만 채운 새 인스턴스를 반환한다.
  - T merge()
    - 원본에 대조군의 변경을 적용하고, `preflight()`와 같은 변경 필드만 담은 별도 인스턴스를 반환한다.
## diff field
- 대조군 값이 `null`인 필드는 변경 필드에서 제외하며 병합 시 원본 값을 유지한다.
- primitive 단위 field
  - container context 참조
  - source instance value 참조
  - target instance value 참조
  - compare result 참조
- structure field
  - field type 기준 diff context 를 가진다
  - diff context 의 필드를 기준으로 compare result 를 산정한다.
