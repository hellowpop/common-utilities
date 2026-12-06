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

  function status(label, state, message) {
    $('hazelcast-status').textContent = label;
    $('hazelcast-status').dataset.state = state;
    $('hazelcast-message').textContent = message;
  }

  function renderRows(rows) {
    for (const { name, serviceName } of rows) {
      const row = document.createElement('tr');
      const objectCell = document.createElement('td');
      const serviceCell = document.createElement('td');
      objectCell.textContent = name;
      serviceCell.textContent = serviceName;
      row.append(objectCell, serviceCell);
      objects.append(row);
    }
    grid.hidden = rows.length === 0;
  }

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
      const response = await fetch('/test/server-resources/hazelcast', {
        method: 'POST',
        mode: 'same-origin',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(config),
        signal: AbortSignal.timeout(40000)
      });
      const result = await response.json().catch(() => null);
      if (!response.ok || !Array.isArray(result)) {
        status('실패', 'error', result?.message || `객체 목록 조회에 실패했습니다. (HTTP ${response.status})`);
        return;
      }
      renderRows(result);
      status('조회 완료', 'success', result.length ? `${result.length}개 객체` : '표시할 분산 객체가 없습니다.');
    } catch (error) {
      status('실패', 'error', error.name === 'TimeoutError' ? '서버 응답 대기시간을 초과했습니다.' : '서버에 요청을 보내지 못했습니다.');
    } finally {
      fields.disabled = false;
    }
  });
})();
