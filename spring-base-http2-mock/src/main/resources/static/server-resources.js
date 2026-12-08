'use strict';

(() => {
  const $ = id => document.getElementById(id);
  const tabs = [
    { button: $('mock-tab'), panel: $('mock-panel') },
    { button: $('resources-tab'), panel: $('resources-panel') }
  ];

  function selectTab(index) {
    tabs.forEach(({ button, panel }, position) => {
      const selected = position === index;
      button.setAttribute('aria-selected', String(selected));
      button.tabIndex = selected ? 0 : -1;
      panel.hidden = !selected;
    });
  }

  tabs.forEach(({ button }, index) => {
    button.addEventListener('click', () => selectTab(index));
    button.addEventListener('keydown', event => {
      const destination = { ArrowLeft: 1 - index, ArrowRight: 1 - index, Home: 0, End: 1 }[event.key];
      if (destination === undefined) return;
      event.preventDefault();
      selectTab(destination);
      tabs[destination].button.focus();
    });
  });

  const fields = $('hazelcast-fields');
  const grid = $('hazelcast-grid');
  const objects = $('hazelcast-objects');
  const detail = $('hazelcast-detail');
  const mapForm = $('hazelcast-map-form');
  const queueDetail = $('hazelcast-queue-detail');
  const topicForm = $('hazelcast-topic-form');
  const mapResult = $('hazelcast-map-result');
  const queueSamples = $('hazelcast-queue-samples');
  const detailMessage = $('hazelcast-detail-message');
  const mapFields = $('hazelcast-map-fields');
  const queueRefresh = $('hazelcast-queue-refresh');
  const topicFields = $('hazelcast-topic-fields');
  let selected;

  function status(label, state, message) {
    $('hazelcast-status').textContent = label;
    $('hazelcast-status').dataset.state = state;
    $('hazelcast-message').textContent = message;
  }

  async function post(path, data) {
    const response = await fetch(path, {
      method: 'POST',
      mode: 'same-origin',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(data),
      signal: AbortSignal.timeout(40000)
    });
    const result = await response.json().catch(() => null);
    if (!response.ok || result === null) {
      throw new Error(result?.message || `Hazelcast 요청에 실패했습니다. (HTTP ${response.status})`);
    }
    return result;
  }

  function failureMessage(error) {
    if (error.name === 'TimeoutError') return '서버 응답 대기시간을 초과했습니다.';
    return error.name === 'TypeError' ? '서버에 요청을 보내지 못했습니다.' : error.message;
  }

  function renderRows(rows, connection) {
    for (const object of rows) {
      const row = document.createElement('tr');
      const objectCell = document.createElement('td');
      const serviceCell = document.createElement('td');
      const open = document.createElement('button');
      open.type = 'button';
      open.className = 'resource-object-link';
      open.textContent = object.name || '(빈 이름)';
      open.addEventListener('click', () => showDetail(object, connection));
      objectCell.append(open);
      serviceCell.textContent = object.serviceName;
      row.append(objectCell, serviceCell);
      objects.append(row);
    }
    grid.hidden = rows.length === 0;
  }

  function showDetail({ name, serviceName, kind }, connection) {
    selected = { name, serviceName, connection };
    $('hazelcast-detail-title').textContent = name || '(빈 이름)';
    $('hazelcast-detail-type').textContent = serviceName;
    mapForm.hidden = kind !== 'MAP';
    queueDetail.hidden = kind !== 'QUEUE';
    topicForm.hidden = kind !== 'TOPIC';
    mapFields.disabled = false;
    queueRefresh.disabled = false;
    topicFields.disabled = false;
    $('hazelcast-map-key').value = '';
    $('hazelcast-map-value').value = '';
    $('hazelcast-topic-value').value = '';
    mapResult.hidden = true;
    mapResult.textContent = '';
    $('hazelcast-queue-count').textContent = '전체 건수';
    queueSamples.replaceChildren();
    detailMessage.textContent = mapForm.hidden && queueDetail.hidden && topicForm.hidden ? '이 객체 유형은 기본 정보만 표시합니다.' : '';
    detailMessage.dataset.state = '';
    detail.showModal();
    if (kind === 'MAP') $('hazelcast-map-key').focus();
    if (kind === 'TOPIC') $('hazelcast-topic-value').focus();
    if (kind === 'QUEUE') loadQueue();
  }

  async function operate(operation, data, controls, onSuccess) {
    if (!detail.open || controls.disabled) return;
    const target = selected;
    controls.disabled = true;
    detailMessage.dataset.state = '';
    detailMessage.textContent = 'Hazelcast 작업을 수행하는 중입니다.';
    try {
      const result = await post('/test/server-resources/hazelcast/object', { ...target, operation, data });
      if (detail.open && selected === target) detailMessage.textContent = onSuccess(result);
    } catch (error) {
      if (detail.open && selected === target) {
        detailMessage.dataset.state = 'error';
        detailMessage.textContent = failureMessage(error);
      }
    } finally {
      if (selected === target) controls.disabled = false;
    }
  }

  mapForm.addEventListener('submit', event => {
    event.preventDefault();
    const operation = event.submitter?.value === 'MAP_PUT' ? 'MAP_PUT' : 'MAP_GET';
    const data = { key: $('hazelcast-map-key').value };
    if (operation === 'MAP_PUT') data.value = $('hazelcast-map-value').value;
    mapResult.hidden = true;
    return operate(operation, data, mapFields, result => {
      if (operation === 'MAP_PUT') return result.message;
      if (!result.found) return '입력한 키를 찾을 수 없습니다.';
      mapResult.textContent = result.value;
      mapResult.hidden = false;
      return '값을 찾았습니다.';
    });
  });

  function loadQueue() {
    return operate('QUEUE_SAMPLE', {}, queueRefresh, result => {
      $('hazelcast-queue-count').textContent = `전체 ${result.count}건`;
      queueSamples.replaceChildren();
      for (const sample of result.samples) {
        const item = document.createElement('li');
        item.textContent = sample;
        queueSamples.append(item);
      }
      if (result.headOnly) return '큰 Queue는 첫 항목만 표시합니다.';
      return result.samples.length ? `상위 ${result.samples.length}건을 표시합니다.` : '표시할 항목이 없습니다.';
    });
  }
  queueRefresh.addEventListener('click', loadQueue);

  topicForm.addEventListener('submit', event => {
    event.preventDefault();
    return operate('TOPIC_PUBLISH', { value: $('hazelcast-topic-value').value }, topicFields, result => {
      $('hazelcast-topic-value').value = '';
      return result.message;
    });
  });

  $('hazelcast-form').addEventListener('submit', async event => {
    event.preventDefault();
    if (fields.disabled) return;
    const config = {
      clusterName: $('hazelcast-cluster').value.trim(),
      addresses: $('hazelcast-addresses').value.split(/[,\r\n]+/).map(address => address.trim()).filter(Boolean),
      connectTimeoutSeconds: Number($('hazelcast-timeout').value)
    };
    fields.disabled = true;
    grid.hidden = true;
    objects.replaceChildren();
    status('조회 중', 'busy', 'Hazelcast에 연결하는 중입니다.');
    try {
      const result = await post('/test/server-resources/hazelcast', config);
      renderRows(result, config);
      status('조회 완료', 'success', result.length ? `${result.length}개 객체` : '표시할 분산 객체가 없습니다.');
    } catch (error) {
      status('실패', 'error', failureMessage(error));
    } finally {
      fields.disabled = false;
    }
  });
})();
