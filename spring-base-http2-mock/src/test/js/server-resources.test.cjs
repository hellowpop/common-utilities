const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

function page(responses) {
  const nodes = new Map();
  const requests = [];
  function element() {
    return {
      children: [], dataset: {}, attributes: {},
      setAttribute(key, value) { this.attributes[key] = value; },
      addEventListener(name, action) { this[name] = action; },
      replaceChildren(...children) { this.children = children; },
      append(...children) { this.children.push(...children); },
      focus() { this.focused = true; }
    };
  }
  function get(id) {
    if (!nodes.has(id)) nodes.set(id, element());
    return nodes.get(id);
  }
  get('hazelcast-cluster').value = 'dev';
  get('hazelcast-addresses').value = 'localhost:5701,\n[::1]:5702';
  get('hazelcast-timeout').value = '5';
  vm.runInNewContext(fs.readFileSync(path.resolve(__dirname, '../../main/resources/static/server-resources.js'), 'utf8'), {
    document: { getElementById: get, createElement: element },
    AbortSignal,
    fetch: async (url, options) => {
      requests.push({ url, body: JSON.parse(options.body) });
      return responses.shift();
    }
  });
  return { get, requests };
}

test('server resources tab submits client settings and displays object names as text', async () => {
  const { get, requests } = page([{ ok: true, json: async () => [{ name: '<map>', serviceName: 'mapService' }] }]);
  get('resources-tab').click();
  assert.equal(get('resources-tab').attributes['aria-selected'], 'true');
  assert.equal(get('resources-panel').hidden, false);
  assert.equal(get('mock-panel').hidden, true);
  await get('hazelcast-form').submit({ preventDefault() {} });
  assert.deepEqual(requests, [{
    url: '/test/server-resources/hazelcast',
    body: { clusterName: 'dev', addresses: ['localhost:5701', '[::1]:5702'], connectTimeoutSeconds: 5 }
  }]);
  assert.deepEqual(get('hazelcast-objects').children[0].children.map(cell => cell.textContent), ['<map>', 'mapService']);
  assert.equal(get('hazelcast-fields').disabled, false);
});

test('failed reconnect clears the previous object list and shows the server message', async () => {
  const { get } = page([
    { ok: true, json: async () => [{ name: 'first', serviceName: 'queueService' }] },
    { ok: false, json: async () => ({ message: '연결 실패' }) }
  ]);
  await get('hazelcast-form').submit({ preventDefault() {} });
  await get('hazelcast-form').submit({ preventDefault() {} });
  assert.deepEqual(get('hazelcast-objects').children, []);
  assert.equal(get('hazelcast-grid').hidden, true);
  assert.equal(get('hazelcast-message').textContent, '연결 실패');
});
