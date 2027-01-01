import {Fragment,useState} from 'react';
import {modes,repos,results,type Result} from './data';

const metrics={time:'Execution time',tokens:'AI tokens',calls:'AI calls'};
type Metric=keyof typeof metrics;
const outcomes:Record<string,string>={COMPLETED:'Completed',NEEDS_HUMAN_REVIEW:'Review',ERROR:'Error',TIMEOUT:'Timeout'};
const repoName=(r:Result)=>repos.find(x=>x.id===r.repo)!.name;
const strategy=(r:Result)=>modes.find(x=>x.id===r.mode)!.name;
const fmt=(n:number|null)=>n===null?'N/A':n.toLocaleString('en-US');
function value(r:Result,m:Metric){
 if(m!=='time')return r[m];
 const [min,sec]=r.time.replace('+','').split(':').map(Number);
 return min*60+sec;
}
function RunDetails({run:r,replay}:{run:Result;replay:(r:Result)=>void}){
 return <div className="run-info">
  <strong>{repoName(r)} · {strategy(r)} · {r.status==='NEEDS_HUMAN_REVIEW'?'Human review required':outcomes[r.status]}</strong>
  <p>{r.note}</p>
  <div className="case-results">{[[r.tests,'Tests'],[r.time,'Time (mm:ss)'],[fmt(r.tokens),'AI tokens'],[fmt(r.calls),'AI calls'],[fmt(r.retries),'Retries']].map(([v,l])=><div key={l}><strong>{v}</strong>{l}</div>)}</div>
  <div className="actions"><button className="primary" onClick={()=>replay(r)}>Replay in Workbench →</button>
   {r.repo==='spring-petclinic'&&r.mode==='hybrid'&&<a className="secondary" href={import.meta.env.BASE_URL+'reports/petclinic-hybrid.html'} target="_blank" rel="noreferrer">View report ↗</a>}
  </div>
 </div>
}

type Props={initialRepo:string;notes:string;replay:(r:Result)=>void};
function exportCsv(rows:Result[]){
 const lines=[['Repository','Strategy','Tests','Duration (mm:ss)','AI tokens','AI calls','Repair retries','Outcome','Notes'],
 ...rows.map(r=>[repoName(r),strategy(r),r.tests,r.time,r.tokens,r.calls,r.retries,r.status,r.note])];
 const csv=lines.map(line=>line.map(v=>'"'+String(v??'').replaceAll('"','""')+'"').join(',')).join('\r\n');
 const link=document.createElement('a');
 link.href=URL.createObjectURL(new Blob(['\uFEFF',csv],{type:'text/csv;charset=utf-8'}));
 link.download='modernizer-benchmarks.csv';link.click();
 setTimeout(()=>URL.revokeObjectURL(link.href),1000);
}

export function Benchmarks({initialRepo,notes,replay}:Props){
 const [metric,choose]=useState<Metric>('time');
 const [repo,setRepo]=useState(initialRepo);
 const [mode,setMode]=useState('all');
 const [status,setStatus]=useState('all');
 const [cell,setCell]=useState<Result|null>(null);
 const [expanded,expand]=useState<Result|null>(null);
 const [sort,order]=useState<{by:Metric;dir:number}|null>(null);
 const groups=repos.filter(x=>repo==='all'||repo===x.id);
 const rows=results.filter(r=>(repo==='all'||repo===r.repo)&&(mode==='all'||mode===r.mode)&&(status==='all'||status===r.status));
 if(sort)rows.sort((a,b)=>{
  const x=value(a,sort.by),y=value(b,sort.by);
  if(x===null||y===null)return Number(x===null)-Number(y===null);
  return (x-y)*sort.dir;
 });
 const max=Math.max(1,...results.map(r=>value(r,metric)??0));
 const count=(s:string)=>results.filter(r=>r.status===s).length;
 const repositoryFilter=(name:string)=><select aria-label={name} value={repo} onChange={e=>{setRepo(e.target.value);setCell(null);expand(null)}}>
  <option value="all">All repositories</option>{repos.map(r=><option key={r.id} value={r.id}>{r.name}</option>)}
 </select>;
 function sortable(by:Metric,label:string){
  const dir=sort?.by===by?sort.dir:0;
  return <th aria-sort={dir===1?'ascending':dir===-1?'descending':'none'}><button onClick={()=>order({by,dir:dir===1?-1:1})}>{label} {dir===1?'↑':dir===-1?'↓':'↕'}</button></th>
 }
 return <section className="section experiments">
  <div className="page-title"><h1>Evidence, not promises<span>.</span></h1>
   <p>Four Java 8 projects, three migration strategies. Compare what passed, what failed and how much AI each run used.</p>
  </div>
  <div className="bench-summary">
   <div><strong>{results.length}</strong><span>Recorded runs</span></div>
   <div><strong>{count('COMPLETED')}</strong><span>Completed</span></div>
   <div><strong>{count('NEEDS_HUMAN_REVIEW')}</strong><span>Human review required</span></div>
   <div><strong>{count('ERROR')+count('TIMEOUT')}</strong><span>Error or timeout</span></div>
  </div>
  <section className="panel">
   <div className="section-heading"><h2>Strategy comparison</h2>{repositoryFilter('Chart repository')}</div>
   <div className="switch" role="group" aria-label="Chart metric">{(Object.keys(metrics) as Metric[]).map(m=>
    <button key={m} aria-pressed={metric===m} className={metric===m?'selected':''} onClick={()=>choose(m)}>{metrics[m]}</button>
   )}</div>
   <p>{metric==='time'?'Elapsed time (mm:ss) includes incomplete runs. A shorter run can mean an early failure.':'N/A means no measurement was recorded. OpenRewrite runs without AI.'}</p>
   {groups.map(g=><div className="bar-group" key={g.id}><h3>{g.name}</h3>
    {results.filter(r=>r.repo===g.id).map(r=>{
     const v=value(r,metric),label=metric==='time'?r.time:fmt(v);
     return <button type="button" key={r.mode} className={'bar-row '+r.mode} onClick={()=>{
      setCell(r);requestAnimationFrame(()=>document.getElementById('matrix-detail')?.scrollIntoView({block:'center'}))
     }}><span className="bar-tip">{g.name} · {metrics[metric]} {label} · {r.note}</span>
      <span><i/>{strategy(r)}</span>
      <span className="track">{v!==null&&<span style={{width:(100*v/max)+'%'}}/>}</span>
      <strong>{label}</strong><small className={r.status}>{outcomes[r.status]}</small>
     </button>
    })}
   </div>)}
  </section>
  <section className="panel">
   <h2>Migration outcomes</h2><p>Select an outcome or a chart bar to inspect the recorded run.</p>
   <div className="outcome-key"><span>✓ Completed</span><span>! Review required</span><span>× Execution error</span><span>◷ Time limit reached</span></div>
   <div className="matrix">
    <span>Repository</span>{modes.map(m=><span key={m.id}>{m.name}</span>)}
    {groups.map(g=><Fragment key={g.id}><strong>{g.name}</strong>{modes.map(m=>{
     const r=results.find(x=>x.repo===g.id&&x.mode===m.id)!;
     return <button key={m.id} className={r.status} aria-label={g.name+', '+m.name+', '+outcomes[r.status]} aria-expanded={cell===r} onClick={()=>setCell(cell===r?null:r)}>
      <b aria-hidden="true">{{COMPLETED:'✓',NEEDS_HUMAN_REVIEW:'!',ERROR:'×',TIMEOUT:'◷'}[r.status]}</b>{outcomes[r.status]}</button>
    })}</Fragment>)}
   </div>
   {cell&&<div id="matrix-detail"><RunDetails run={cell} replay={replay}/></div>}
  </section>
  <section className="panel">
   <div className="section-heading"><h2>Detailed results</h2><small aria-live="polite">{rows.length} of {results.length} runs</small></div>
   <button className="text-button csv-link" disabled={!rows.length} onClick={()=>exportCsv(rows)}>Export CSV ({rows.length} runs) ↓</button>
   <div className="filters">
    {repositoryFilter('Results repository')}
    <select aria-label="Strategy" value={mode} onChange={e=>{setMode(e.target.value);expand(null)}}><option value="all">All strategies</option>{modes.map(m=><option key={m.id} value={m.id}>{m.name}</option>)}</select>
    <select aria-label="Outcome" value={status} onChange={e=>{setStatus(e.target.value);expand(null)}}><option value="all">All outcomes</option>{Object.entries(outcomes).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select>
    <button className="text-button" onClick={()=>{setRepo('all');setMode('all');setStatus('all');order(null);expand(null);setCell(null)}}>Reset</button>
   </div>
   {rows.length?<div className="table-scroll"><table aria-label="Archived benchmark runs"><thead><tr>
    <th>Repository</th><th>Strategy</th><th>Tests</th>{sortable('time','Time')}{sortable('tokens','AI tokens')}<th>Retries</th><th>Outcome</th>
   </tr></thead><tbody>{rows.map(r=><Fragment key={r.repo+r.mode}>
    <tr className="result-line" onClick={()=>expand(expanded===r?null:r)}>
     <td><button aria-expanded={expanded===r} aria-label={repoName(r)+', '+strategy(r)}>{expanded===r?'−':'+'} {repoName(r)}</button></td>
     <td><span className={'mode-tag '+r.mode}>{strategy(r)}</span></td>
     <td data-label="Tests">{r.tests}</td><td data-label="Time">{r.time}</td><td data-label="AI tokens">{fmt(r.tokens)}</td><td data-label="Retries">{fmt(r.retries)}</td><td data-label="Outcome"><small className={r.status}>{outcomes[r.status]}</small></td>
    </tr>
    {expanded===r&&<tr><td colSpan={7} className="detail-cell"><RunDetails run={r} replay={replay}/></td></tr>}
   </Fragment>)}</tbody></table></div>:<p>No runs match these filters. Reset to see all recorded runs.</p>}
   <p>Repository selection applies across the chart, matrix and table. Strategy and outcome filters apply to the table only.</p>
  </section>
  <section className="findings"><h2>Key findings</h2>
   <div className="strategies">
    <article><h3>25% fewer tokens</h3><p>On Employee CRUD, Hybrid used 9,738 tokens versus 12,989 for AI only. Both runs ended with compiler errors.</p></article>
    <article><h3>41/41 preserved</h3><p>Hybrid and OpenRewrite both preserved the recorded PetClinic test count. One test was already disabled.</p></article>
    <article><h3>48 → 36 errors</h3><p>On JDK 8 APIs, Hybrid reduced compiler errors by a quarter over three repair attempts. The project still needed manual fixes.</p></article>
   </div>
  </section>
  <details className="panel methodology"><summary>Benchmark methodology</summary>
   <p>Each of the four projects ({repos.map(r=>r.name).join(', ')}) ran once per strategy in the original local experiment. Docker isolated Maven tests on Java 8 and Java 21. These are individual observations, not averages.</p>
   <p>OpenRewrite used deterministic recipes. AI only used local Ollama inference. Hybrid combined recipes with targeted AI repair. AI-enabled runs allowed up to three repair attempts.</p>
   <p>Time covers the whole run in minutes and seconds. The PetClinic AI-only run was cancelled after 30:50, so its time is a lower bound. AI calls count model requests. Tokens include input and output. N/A and dashes indicate missing data.</p>
   <p>Test counts follow the original collector, which included one previously disabled PetClinic test. Review means manual intervention was required. The Security Portal Hybrid error predates a fix for empty AI patches. Historical outcomes remain unchanged.</p>
   <a className="text-button" href={notes} target="_blank" rel="noreferrer">Full experimental notes ↗</a>
  </details>
 </section>
}
