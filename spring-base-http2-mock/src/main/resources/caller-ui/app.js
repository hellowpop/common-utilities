'use strict';
const $=id=>document.getElementById(id);
let csrf='',definition=null,currentRun=null,source=null,scenarioPage=0,historyPage=0,requestPage=0,scenarioRows=[],historyRows=[],requestRows=[],requestFilters=null;
const terminal=s=>['COMPLETED','FAILED','CANCELLED','INTERRUPTED'].includes(s);
const pretty=value=>JSON.stringify(value,null,2);
function message(text){$('message').textContent=text;$('message').hidden=!text;}
async function api(path,method='GET',body){const response=await fetch('/api'+path,{method,headers:{'Content-Type':'application/json',...(method==='GET'?{}:{'X-CSRF-Token':csrf})},body:body===undefined?undefined:JSON.stringify(body)});let data;try{data=await response.json();}catch{throw Error('서버 응답을 읽을 수 없습니다.');}if(!response.ok)throw Error(data.detail||data.title||response.status);return data;}
function action(fn){return async()=>{try{await fn();}catch(error){message(error.message);}};}
async function yamlResponse(path,body,type){const response=await fetch('/api/scenarios/'+path,{method:'POST',headers:{'Content-Type':type,'X-CSRF-Token':csrf},body});if(!response.ok){let problem;try{problem=await response.json();}catch{}throw Error(problem?.detail||problem?.title||response.status);}return response;}
async function downloadYaml(){const response=await yamlResponse('export',JSON.stringify(read()),'application/json');const blob=await response.blob(),url=URL.createObjectURL(blob),link=document.createElement('a');link.href=url;link.download='scenario.yml';document.body.append(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);message('전체 설정을 scenario.yml로 다운로드했습니다.');}
function openYaml(){$('yaml-input').value='';$('yaml-file').value='';$('yaml-error').textContent='';$('yaml-dialog').showModal();$('yaml-input').focus();}
async function importYaml(){const response=await yamlResponse('import',$('yaml-input').value,'application/yaml');const draft=await response.json();populate(draft);tab('edit');$('yaml-dialog').close();message('YAML을 새 시나리오로 불러왔습니다. 내용을 확인한 후 저장하세요.');}
function tab(id){for(const [name,section]of [['edit','editor'],['history','history'],['detail','detail']]){$(section).hidden=name!==id;$(name+'-tab').classList.toggle('selected',name===id);}}
function read(){const s=JSON.parse($('definition').value);if(!s.paths||!Array.isArray(s.paths))throw Error('paths 배열이 필요합니다.');return s;}
function executionFields(){const duration=$('execution-mode').value==='DURATION';$('loops').disabled=duration;$('duration').disabled=!duration;}
function populate(s){s=CallerPathModel.normalizeScenario(s);definition=s;$('definition').value=pretty(s);$('title').value=s.title;$('base').value=s.endpointBaseUrl;$('tls-verification').value=String(s.skipTlsVerification);$('workers').value=s.maxWorkers;$('ramp').value=s.rampUpSeconds;$('loops').value=s.loopCount;$('execution-mode').value=s.executionMode;$('duration').value=s.durationSeconds;executionFields();$('retention').value=s.bodyRetention;$('editor-title').textContent=s.id?s.title:'새 시나리오';$('version').textContent=s.id?'version '+s.version:'저장 전';$('delete').disabled=!s.id;$('validate').disabled=!s.id;$('start').disabled=!s.id;estimate(s);pathEditor.render(s);}
function estimate(s){try{$('estimate').textContent=CallerPathModel.executionEstimate(s);}catch(error){$('estimate').textContent=error.message;}}
function fields(){try{const s=read();s.title=$('title').value;s.endpointBaseUrl=$('base').value;s.skipTlsVerification=$('tls-verification').value==='true';s.maxWorkers=Number($('workers').value);s.rampUpSeconds=Number($('ramp').value);s.loopCount=Number($('loops').value);s.executionMode=$('execution-mode').value;s.durationSeconds=Number($('duration').value);executionFields();s.bodyRetention=$('retention').value;$('definition').value=pretty(s);definition=s;estimate(s);pathEditor.render(s);}catch(error){message(error.message);}}
function jsonError(text){$('json-error').textContent=text;$('json-error').hidden=!text;}
function syncJsonScroll(){$('json-highlight').scrollTop=$('json-draft').scrollTop;$('json-highlight').scrollLeft=$('json-draft').scrollLeft;}
function highlightJson(){const fragment=document.createDocumentFragment();for(const token of CallerJson.tokenize($('json-draft').value)){const span=document.createElement('span');span.className='json-'+token.kind;span.textContent=token.text;fragment.append(span);}fragment.append(document.createTextNode('\n'));$('json-code').replaceChildren(fragment);syncJsonScroll();}
function openJson(){const s=read();$('json-draft').value=pretty(s);jsonError('');highlightJson();$('json-dialog').showModal();$('json-draft').focus();$('json-draft').setSelectionRange(0,0);$('json-draft').scrollTop=0;$('json-draft').scrollLeft=0;syncJsonScroll();}
function jsonDraft(){const s=JSON.parse($('json-draft').value);if(!s||typeof s!=='object'||Array.isArray(s)||!Array.isArray(s.paths))throw Error('시나리오 객체와 paths 배열이 필요합니다.');return s;}
function jsonAction(fn){return()=>{try{fn();jsonError('');}catch(error){jsonError(error.message);}};}
function applyJson(){const s=jsonDraft();populate(s);$('json-dialog').close();}
async function loadScenarios(){scenarioRows=await api('/scenarios?title='+encodeURIComponent($('scenario-search').value)+'&page='+scenarioPage);$('scenarios').replaceChildren();for(const s of scenarioRows){const b=document.createElement('button');b.className='scenario-item'+(definition?.id===s.id?' active':'');b.textContent=s.title;const small=document.createElement('small');small.textContent=s.maxWorkers+' workers · '+s.paths.length+' paths · v'+s.version;b.append(small);b.addEventListener('click',action(async()=>{populate(await api('/scenarios/'+s.id));tab('edit');message('');await loadScenarios();}));$('scenarios').append(b);}if(!scenarioRows.length){const p=document.createElement('p');p.className='muted';p.textContent='저장된 시나리오가 없습니다.';$('scenarios').append(p);}}
async function save(){const s=read();CallerPathModel.validateExecution(s);for(const p of s.paths)CallerPathModel.validateDelay(p.delay);const result=await api('/scenarios'+(s.id?'/'+s.id:''),s.id?'PUT':'POST',s);populate(result);await loadScenarios();message('시나리오를 저장했습니다.');}
function time(s){return s?new Date(s).toLocaleString('ko-KR',{timeZone:'Asia/Seoul'}):'—';}
function td(row,text,small){const cell=document.createElement('td');cell.textContent=text??'—';if(small){const span=document.createElement('small');span.textContent=small;cell.append(span);}row.append(cell);}
async function history(){let q=new URLSearchParams({page:historyPage,title:$('history-title').value,status:$('history-status').value});for(const key of ['from','to'])if($(key).value)q.set(key,new Date($(key).value).toISOString());historyRows=await api('/runs?'+q);$('history-rows').replaceChildren();for(const r of historyRows){const tr=document.createElement('tr');tr.className='clickable';td(tr,r.title,r.id);td(tr,time(r.startedAt));td(tr,r.status,r.outcome);td(tr,CallerPathModel.runCountSummary(r),r.executionMode==='DURATION'?(r.durationSeconds+'초 · 시간 기준'):undefined);td(tr,r.failed);const controls=document.createElement('td');const remove=document.createElement('button');remove.type='button';remove.className='danger subtle';remove.textContent='삭제';remove.disabled=!terminal(r.status);remove.title=remove.disabled?'실행 종료 후 삭제할 수 있습니다.':'실행 이력 삭제';remove.addEventListener('click',event=>{event.stopPropagation();return action(()=>deleteRun(r))();});controls.append(remove);tr.append(controls);tr.addEventListener('click',action(()=>openRun(r.id)));$('history-rows').append(tr);}$('history-page').textContent=historyPage+1;$('history-prev').disabled=historyPage===0;$('history-next').disabled=historyRows.length<20;}
async function deleteRun(run){
 if(!terminal(run.status))return;
 if(!confirm('실행 이력 "'+run.title+'"을 삭제할까요? 요청 결과, 보관 본문, 로그도 함께 삭제되며 복구할 수 없습니다.'))return;
 await api('/runs/'+run.id,'DELETE');
 if(currentRun===run.id){
  if(source){source.close();source=null;}currentRun=null;resetRequests();
  showRun({title:'실행을 선택하세요',status:'—',outcome:'—',persistenceState:'OK'});
  $('run-meta').textContent='';$('cancel').disabled=true;$('hook-detail').textContent='';$('log-content').textContent='';
 }
 await history();if(!historyRows.length&&historyPage>0){historyPage--;await history();}
 message('실행 이력을 삭제했습니다.');
}
async function openRun(id){if(source)source.close();currentRun=id;requestPage=0;tab('detail');message('');const run=await api('/runs/'+id);showRun(run);resetRequests();if(!terminal(run.status)){source=new EventSource('/api/runs/'+id+'/events');source.addEventListener('progress',event=>{try{const r=JSON.parse(event.data);showRun(r);if(terminal(r.status)){source.close();results().catch(e=>message(e.message));}}catch(e){message(e.message);}});source.onerror=()=>{$('run-meta').textContent+=' · 연결 재시도 중';};}}
function durationTime(ms){return ms==null?'—':(ms/1000).toLocaleString('ko-KR',{maximumFractionDigits:1})+'초';}

function emptyRow(id,columns,text='집계 결과가 없습니다.'){
 const row=document.createElement('tr');const cell=document.createElement('td');cell.colSpan=columns;cell.textContent=text;row.append(cell);$(id).append(row);
}
function gridRows(id,rows,columns){
 $(id).replaceChildren();for(const values of rows){const row=document.createElement('tr');for(const value of values)td(row,value);$(id).append(row);}if(!rows.length)emptyRow(id,columns);
}
function metricValue(value,unit='',digits=2){return value==null?'—':Number(value).toLocaleString('ko-KR',{minimumFractionDigits:digits,maximumFractionDigits:digits})+unit;}
function showSummaryTables(r){
 gridRows('run-stats',[...Object.entries(r.statusCounts||{}).map(([code,count])=>['HTTP',code,metricValue(count,'',0)]),...Object.entries(r.errorCounts||{}).map(([code,count])=>['오류',code,metricValue(count,'',0)])],3);
 const latency=r.latency||{};
 gridRows('latency',[
 ['처리량',metricValue(r.throughput),'req/s'],['송신',metricValue(r.sentBytes,'',0),'bytes'],['수신',metricValue(r.receivedBytes,'',0),'bytes'],['지연 표본 수',metricValue(latency.samples,'',0),'건'],
 ...[['최소','minMillis'],['평균','meanMillis'],['최대','maxMillis'],['P50','p50Millis'],['P95','p95Millis'],['P99','p99Millis']].map(([label,key])=>[label+(latency.approximate&&key.startsWith('p')?' (근사)':''),metricValue(latency[key]),'ms'])],3);
 const paths=new Map((r.snapshot?.paths||[]).map(path=>[path.id,path]));
 gridRows('path-stats',(r.pathStatistics||[]).map(stat=>{const path=paths.get(stat.pathId);return [path?.name||stat.pathId,path?.requestPath||stat.pathId,...['completed','succeeded','failed'].map(key=>metricValue(stat[key],'',0))];}),5);
}
function clearRequestDetail(){$('request-detail').textContent='';$('request-artifacts').replaceChildren();}
function resetRequests(){
 requestFilters=null;requestPage=0;requestRows=[];$('request-results').hidden=true;$('request-rows').replaceChildren();clearRequestDetail();$('request-query').open=false;
 for(const id of ['request-status','request-worker','request-min-elapsed','request-max-elapsed'])$(id).value='';
}
async function searchRequests(){
 if(!currentRun)return;const filters={};
 for(const [id,key,min,max,integer] of [['request-status','status',100,599,true],['request-worker','workerIndex',1,32,true],['request-min-elapsed','minElapsedMillis',0,Number.MAX_SAFE_INTEGER,false],['request-max-elapsed','maxElapsedMillis',0,Number.MAX_SAFE_INTEGER,false]]){
  const value=$(id).value.trim();if(!value)continue;const n=Number(value);if(!Number.isFinite(n)||n<min||n>max||(integer&&!Number.isInteger(n)))throw Error('응답코드, Worker, 소요시간 조건을 확인하세요.');filters[key]=value;
 }
 if(filters.minElapsedMillis&&filters.maxElapsedMillis&&Number(filters.minElapsedMillis)>Number(filters.maxElapsedMillis))throw Error('최소 소요시간은 최대 소요시간 이하여야 합니다.');
 requestFilters=filters;requestPage=0;message('');await results();
}

function showRun(r){$('run-title').textContent=r.title;$('run-status').textContent=r.status+' · '+r.outcome;$('run-meta').textContent=r.id+' · '+time(r.startedAt)+' · seed '+r.seed;$('progress-bar').style.width=Math.max(0,Math.min(100,(r.resolvedProgress??r.progress??0)*100))+'%';$('run-duration').hidden=r.executionMode!=='DURATION';$('run-duration').textContent=r.executionMode==='DURATION'?'시간 기준 · 목표 '+r.durationSeconds+'초 · 경과 '+durationTime(r.executionElapsedMillis)+' · 남은 시간 '+durationTime(r.remainingDurationMillis):'';$('metrics').replaceChildren();for(const[label,key]of [['계획','planned'],['완료','completed'],['성공','succeeded'],['실패','failed'],['생략','skipped']]){const box=document.createElement('div');box.className='metric';const l=document.createElement('small');l.textContent=label;const n=document.createElement('strong');n.textContent=key==='planned'&&r.executionMode==='DURATION'?'시간 기준':r[key]==null?'—':r[key].toLocaleString();box.append(l,n);$('metrics').append(box);}$('cancel').disabled=terminal(r.status);$('report').hidden=!terminal(r.status);$('report').href='/api/runs/'+r.id+'/report';$('run-error').textContent=[r.error,r.persistenceState!=='OK'?'저장 상태: '+r.persistenceState:''].filter(Boolean).join('\n');showSummaryTables(r);$('hook-detail').textContent=pretty({hooks:r.hooks,pathIterations:r.pathIterations,hookDetailsTruncated:r.hookDetailsTruncated});$('worker-cards').replaceChildren();for(const w of r.workers||[]){const d=document.createElement('div');d.className='worker';const t=document.createElement('strong');t.textContent='Worker '+w.index;const s=document.createElement('div');s.textContent=w.status+' · '+w.completed+' requests';const timing=document.createElement('div');timing.textContent=time(w.startedAt);d.append(t,s,timing);$('worker-cards').append(d);}}
async function results(){if(!currentRun||!requestFilters)return;const runId=currentRun;const filters=requestFilters;const page=requestPage;const q=new URLSearchParams({...filters,page});const rows=await api('/runs/'+runId+'/requests?'+q);if(runId!==currentRun||filters!==requestFilters||page!==requestPage)return;requestRows=rows;clearRequestDetail();$('request-results').hidden=false;$('request-rows').replaceChildren();for(const r of requestRows){const tr=document.createElement('tr');tr.className='clickable';td(tr,r.pathName,r.id);td(tr,r.workerIndex);td(tr,r.status);td(tr,r.success?'성공':r.errorType||'실패');td(tr,((r.elapsedNanos||0)/1e6).toFixed(2)+' ms');tr.addEventListener('click',action(async()=>{const detail=await api('/runs/'+runId+'/requests/'+r.id);if(runId!==currentRun||requestRows!==rows)return;$('request-detail').textContent=pretty(detail);$('request-artifacts').replaceChildren();for(const kind of ['request','response'])if(detail[kind+'ArtifactId']){const a=document.createElement('a');a.className='button';a.textContent=kind+' 본문 다운로드';a.href='/api/runs/'+currentRun+'/artifacts/'+detail[kind+'ArtifactId'];$('request-artifacts').append(a);}}));$('request-rows').append(tr);}if(!requestRows.length)emptyRow('request-rows',5,'조회 결과가 없습니다.');$('request-page').textContent=requestPage+1;$('request-prev').disabled=requestPage===0;$('request-next').disabled=requestRows.length<20;}
for(const id of ['title','base','tls-verification','workers','ramp','loops','execution-mode','duration','retention']){ $(id).addEventListener('input',fields); $(id).addEventListener('change',fields); }
$('json-open').addEventListener('click',action(openJson));
$('yaml-download').addEventListener('click',action(downloadYaml));
$('yaml-open').addEventListener('click',openYaml);
for(const id of ['yaml-close','yaml-cancel'])$(id).addEventListener('click',()=>$('yaml-dialog').close());
$('yaml-import').addEventListener('click',async()=>{try{await importYaml();}catch(error){$('yaml-error').textContent=error.message;}});
$('yaml-file').addEventListener('change',async()=>{try{const file=$('yaml-file').files[0];if(!file)return;if(file.size>4*1048576)throw Error('YAML 파일은 최대 4 MiB입니다.');const text=await file.text();if(text.length>1048576)throw Error('YAML 본문은 최대 1048576자입니다.');$('yaml-input').value=text;$('yaml-error').textContent='';}catch(error){$('yaml-error').textContent=error.message;$('yaml-input').value='';}});
$('json-close').addEventListener('click',()=>$('json-dialog').close());
$('json-cancel').addEventListener('click',()=>$('json-dialog').close());
$('json-apply').addEventListener('click',jsonAction(applyJson));
$('json-draft').addEventListener('input',()=>{jsonError('');highlightJson();});
$('json-draft').addEventListener('scroll',syncJsonScroll);
$('json-draft').addEventListener('keydown',event=>{if((event.ctrlKey||event.metaKey)&&event.key==='Enter'){event.preventDefault();jsonAction(applyJson)();}});
$('new').addEventListener('click',action(async()=>{populate(await api('/example'));tab('edit');message('');}));
$('save').addEventListener('click',action(save));$('format').addEventListener('click',jsonAction(()=>{$('json-draft').value=pretty(jsonDraft());highlightJson();}));
$('validate').addEventListener('click',action(async()=>{const s=read();const v=await api('/scenarios/'+s.id+'/validate','POST',{});message('저장본 검증 완료 · '+(v.executionMode==='DURATION'?'시간 기준 · 요청 수 미정':v.planned==null?'요청 수 미정':v.planned.toLocaleString()+' 요청'));}));
$('start').addEventListener('click',action(async()=>{await save();const r=await api('/scenarios/'+definition.id+'/runs','POST',{});await openRun(r.id);}));
$('delete').addEventListener('click',action(async()=>{if(!definition?.id)return;if(!confirm('시나리오를 삭제할까요? 실행 이력은 유지됩니다.'))return;await api('/scenarios/'+definition.id,'DELETE');populate(await api('/example'));await loadScenarios();message('시나리오를 삭제했습니다.');}));
$('scenario-search').addEventListener('change',action(async()=>{scenarioPage=0;await loadScenarios();}));$('scenario-more').addEventListener('click',action(async()=>{scenarioPage=scenarioRows.length===20?scenarioPage+1:0;await loadScenarios();}));
$('edit-tab').addEventListener('click',()=>tab('edit'));$('history-tab').addEventListener('click',action(async()=>{tab('history');await history();}));$('detail-tab').addEventListener('click',()=>tab('detail'));
$('refresh-history').addEventListener('click',action(async()=>{historyPage=0;await history();}));$('history-prev').addEventListener('click',action(async()=>{historyPage=Math.max(0,historyPage-1);await history();}));$('history-next').addEventListener('click',action(async()=>{historyPage++;await history();}));
$('cancel').addEventListener('click',action(async()=>{if(currentRun)showRun(await api('/runs/'+currentRun+'/cancel','POST',{}));}));$('refresh-results').addEventListener('click',action(async()=>{if(currentRun)showRun(await api('/runs/'+currentRun));await results();}));for(const id of ['request-status','request-worker','request-min-elapsed','request-max-elapsed']){$(id+'-clear').addEventListener('click',()=>{$(id).value='';$(id).focus();});}$('request-search').addEventListener('submit',event=>{event.preventDefault();action(searchRequests)();});$('request-prev').addEventListener('click',action(async()=>{requestPage=Math.max(0,requestPage-1);await results();}));$('request-next').addEventListener('click',action(async()=>{requestPage++;await results();}));
$('load-logs').addEventListener('click',action(async()=>{if(!currentRun)return;const w=$('log-worker').value;const logs=await api('/runs/'+currentRun+'/logs'+(w?'?workerIndex='+encodeURIComponent(w):''));$('log-content').textContent=pretty(logs.files)+'\n\n'+logs.tail;}));
window.addEventListener('beforeunload',()=>{if(source)source.close();});
const pathEditor=CallerPathUI.create({getScenario:read,setScenario:populate,onError:message});
action(async()=>{csrf=(await api('/csrf')).token;populate(await api('/example'));await loadScenarios();const status=await api('/status');$('connection').textContent=status.degraded?'실행 엔진 점검 필요':'LOCAL · CONNECTED';})();
