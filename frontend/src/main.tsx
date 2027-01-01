import {Architecture} from './Architecture';
import {Benchmarks} from './Benchmarks';
import {Elapsed,Output,Pipeline,timeline} from './Workbench';
import React, {useEffect, useState} from 'react';
import {createRoot} from 'react-dom/client';
import {modes,repos,results,stages, type Mode} from './data';
import './style.css';

type View='Overview'|'Workbench'|'Benchmarks'|'Architecture';
type Job={id:string;repository:string;mode:Mode;status:string;stage:string;startedAt:string;finishedAt:string|null;logs:string[];reportAvailable:boolean;sourceAvailable?:boolean;changesAvailable?:boolean};
const base=import.meta.env.BASE_URL;
const source='https://github.com/anshhgottacode/legacy-java-modernizer';
const demoPR='https://github.com/anshhgottacode/petclinic-modernizer-demo/pull/1';
const fmt=(x:number|null)=>x===null?'—':x.toLocaleString('en-US');
const statusText=(s:string)=>s.replaceAll('_',' ').toLowerCase().replace(/^./,x=>x.toUpperCase());
function Icon({name}:{name:'arrow'|'github'|'play'|'check'|'terminal'|'download'|'branch'|'menu'}) {
 const paths={arrow:'M5 12h14m-6-6 6 6-6 6',github:'M9 19c-4 1-4-2-6-2m12 4v-3c0-1-.3-2-1-2 4-.5 6-2 6-6 0-2-1-3-2-4 .2-1 .2-3 0-4-2 0-3 1-4 1a13 13 0 0 0-6 0C7 5 6 4 4 4c0 1 0 3 1 4-1 1-2 2-2 4 0 4 2 5.5 6 6-1 .5-1 1.5-1 3',play:'m8 5 12 7-12 7z',check:'m5 12 4 4L19 6',terminal:'m5 7 5 5-5 5m8 0h6',download:'M12 3v12m-5-5 5 5 5-5M5 17v4h14v-4',branch:'M6 3v12a3 3 0 0 0 3 3h7m0-12v6a3 3 0 0 1-3 3H6',menu:'M4 6h16M4 12h16M4 18h16'};
 return <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={paths[name]}/></svg>
}
const strategies = [
 ['OpenRewrite','Recipe-driven','Applies repeatable changes to source files and build configuration. Custom application logic may still need attention.'],
 ['AI only','Model-driven','Uses project context to propose edits. Large files can exhaust the model’s context or slow down a run.'],
 ['Hybrid','Recipes + AI','OpenRewrite handles routine changes first. If verification fails, the model uses compiler and test feedback to target repairs.']
];

const safeguards = [
 ['M3 4h18v13H3z M8 21h8 M12 17v4 M7 9l2 2-2 2 M12 13h4','Isolated builds','Docker runs Maven tests against Java 8 and Java 21.'],
 ['M12 2l9 4v6q-1 7-9 10-8-3-9-10V6z M8 12l3 3 5-6','Test integrity','AST checks flag removed assertions and newly disabled tests.'],
 ['M3 4v6h6 M3 10a9 9 0 1 1 2 9 M12 7v6l4 2','Automatic rollback','Repeated regressions trigger a return to a saved Git checkpoint.'],
 ['M5 5h14v14H5z M9 9h6v6H9z M9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3M19 9h3m-3 6h3','Local inference','Ollama runs the model locally without paid API calls.']
];

const stageInfo = [
 ['JavaParser','Migration manifest'],
 ['Docker · Maven','Java 8 test baseline'],
 ['Migration planner','Ordered migration plan'],
 ['OpenRewrite','Updated source and POM'],
 ['Maven · Spring AI · Git','Java 21 test results and repair history'],
 ['AST checks · ReviewerAgent','Review decision and risk level'],
 ['Thymeleaf','Downloadable HTML report']
];

function OverviewDetails({onBenchmarks,onArchitecture}:{onBenchmarks:()=>void;onArchitecture:()=>void}) {
 const [selected,select]=useState(0);
 const run=results.find(r=>r.repo==='spring-petclinic' && r.mode==='hybrid')!;
 return <>
  <section className="metrics-strip" aria-label="Archived benchmark coverage">
   <div><strong>41<span>/41</span></strong><p>PetClinic tests preserved</p></div>
   <div><strong>{repos.length}</strong><p>Benchmark repositories</p></div>
   <div><strong>{results.length}</strong><p>Archived runs</p></div>
   <div><strong>{modes.length}</strong><p>Migration strategies</p></div>
  </section>
  <section className="section">
   <div className="section-heading"><h2>Why hybrid?</h2><button className="text-button" onClick={onBenchmarks}>Compare results <Icon name="arrow"/></button></div>
   <div className="strategies">{strategies.map(([name,label,detail])=>
    <article key={name}><div className="eyebrow">{label}</div><h3>{name}{name==='Hybrid'&&<button className="help-tip" aria-label="How Hybrid works">?<span>OpenRewrite edits first. AI targets remaining build and test failures.</span></button>}</h3><p>{detail}</p></article>
   )}</div>
  </section>
  <section className="section walkthrough">
   <div className="section-heading"><h2>How it works</h2><button className="text-button" onClick={onArchitecture}>Architecture <Icon name="arrow"/></button></div>
   <div className="stage-track" role="group" aria-label="Migration stages">{stages.map((stage,i)=>
    <button key={stage.id} aria-pressed={selected===i} onClick={()=>select(i)}><span>0{i+1}</span>{stage.name}</button>
   )}</div>
   <div className="stage-description" aria-live="polite">
    <div><strong>{stageInfo[selected][0]}</strong><p>{selected===4?'Compiler errors and failing tests guide a limited number of AI repairs. Repeated regressions trigger rollback.':stages[selected].detail}</p></div>
    <div><div className="eyebrow">Output</div>{stageInfo[selected][1]}</div>
   </div>
  </section>
  <section className="section"><h2>Built for verifiable migrations.</h2>
   <div className="safeguards">{safeguards.map(([path,name,detail])=>
    <article key={name}><svg aria-hidden="true" width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"><path d={path}/></svg><h3>{name}</h3><p>{detail}</p></article>
   )}</div>
  </section>
  <section className="section evidence">
   <div><div className="eyebrow">Verified migration · Hybrid</div><h2>Spring PetClinic</h2>
    <p>Java 8 → Java 21 &nbsp; · &nbsp; Spring Boot 2.7.3 → 3.4.x</p>
    <div className="case-results">{[[run.tests,'Tests preserved'],[run.retries,'Repair retries'],[run.tokens?.toLocaleString('en-US'),'Tokens'],[run.time,'Time (mm:ss)']].map(([value,label])=><div key={label}><strong>{value}</strong>{label}</div>)}</div>
   </div>
   <div className="evidence-links">
    <a href={base+'reports/petclinic-hybrid.html'} target="_blank" rel="noreferrer">Migration report <Icon name="arrow"/></a>
    <a href={demoPR} target="_blank" rel="noreferrer">GitHub pull request <Icon name="arrow"/></a>
    <button className="text-button" onClick={onBenchmarks}>All benchmarks <Icon name="arrow"/></button>
   </div>
  </section>
 </>
}

const views:View[]=['Overview','Workbench','Benchmarks','Architecture'];
function currentView(){return views.find(v=>'#/'+v.toLowerCase()===location.hash.toLowerCase())??'Overview'}
function App(){
 const [view,setView]=useState<View>(currentView);
 const [demo,setDemo]=useState(0);
 const [showTop,setShowTop]=useState(false);
 const [expires,setExpires]=useState(0);
 const [copyText,setCopyText]=useState('Copy ID');
 useEffect(()=>{
  const route=()=>{setView(currentView());window.scrollTo(0,0)};
  const scroll=()=>setShowTop(window.scrollY>540);
  window.addEventListener('hashchange',route);window.addEventListener('scroll',scroll);
  return()=>{window.removeEventListener('hashchange',route);window.removeEventListener('scroll',scroll)};
 },[]);
 useEffect(()=>{document.title=view+' | Modernizer · Java 8 to Java 21';if(view!=='Workbench')setPlaying(false)},[view]);
 const [repo,setRepo]=useState('spring-petclinic');
 const [repositoryType,setRepositoryType]=useState<'benchmark'|'external'>('benchmark');
 const [repositoryUrl,setRepositoryUrl]=useState('');
 const [commitSha,setCommitSha]=useState('');
 const [externalReady,setExternalReady]=useState(false);
 const [mode,setMode]=useState<Mode>('hybrid');
 const [filter,setFilter]=useState('all');
 const [runMode,setRunMode]=useState<'archive'|'live'>('archive');
 const [stage,setStage]=useState(0);
 const [playing,setPlaying]=useState(false);
 const [job,setJob]=useState<Job|null>(null);
 const [api,setApi]=useState(import.meta.env.VITE_API_URL || (import.meta.env.DEV?'/api':''));
 const [key,setKey]=useState('');
 const [readKey,setReadKey]=useState('');
 const [jobEndpoint,setJobEndpoint]=useState('');
 const [connected,setConnected]=useState(false);
 const [checking,setChecking]=useState(false);
 const [busy,setBusy]=useState(false);
 const [error,setError]=useState('');
 const [retries,setRetries]=useState(3);
 const selected=results.find(r=>r.repo===repo&&r.mode===mode)!;
 const [replay,setReplay]=useState(0);
 const [connection,setConnection]=useState('Not checked');
 // The archive records outcomes, not individual stage events. Show only an illustrative route.
 const route=timeline(mode).map((s,i)=>({...s,i})).filter(s=>!s.skip&&(selected.status==='COMPLETED'||s.i<=(selected.status==='TIMEOUT'?2:4)));
 const walkthroughEnd=route.length+1;
 const selectedRepo=repos.find(x=>x.id===repo)!;
 const active=job && ['QUEUED','RUNNING'].includes(job.status);
 const external=runMode==='live'&&repositoryType==='external';
 const externalName=repositoryUrl.replace(/\/$/,'').split('/').pop()?.toLowerCase();
 const externalInputValid=!!externalName&&externalName!=='.'&&externalName!=='..'&&!externalName.endsWith('.git')&&/^https:\/\/github\.com\/[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,37}[a-zA-Z0-9])?\/[a-zA-Z0-9_.-]{1,100}\/?$/.test(repositoryUrl)&&/^[0-9a-fA-F]{40}$/.test(commitSha)&&!/^0{40}$/.test(commitSha);
 const endpoint=api.trim().replace(/\/$/,'');
 const nav=(v:View)=>{location.hash='/'+v.toLowerCase();setView(v);if(v!=='Benchmarks')setFilter('all');window.scrollTo({top:0,behavior:'instant'});};
 const activeStage=job?stages.findIndex(s=>s.id===job.stage):-1;
 const logs=job?.logs||[];
 useEffect(()=>{
  if(!playing)return;
  if(stage>=walkthroughEnd){setPlaying(false);return}
  const id=setTimeout(()=>setStage(s=>s+1),1700);
  return()=>clearTimeout(id);
 },[playing,stage,walkthroughEnd]);
 useEffect(()=>{setPlaying(false);setStage(0);},[repo,mode,runMode]);
 useEffect(()=>{setConnected(false);setExternalReady(false);setConnection('Not checked');setError('');setKey('');},[api]);
 useEffect(()=>{setKey('');setError('');},[repositoryType,repositoryUrl,commitSha]);

 useEffect(()=>{if(!job||!active||!jobEndpoint||!readKey)return;
  const controller=new AbortController();let polling=false;
  function expire(){
   controller.abort();window.clearInterval(t);setReadKey('');setJob(j=>j?{...j,status:'ACCESS_EXPIRED'}:null);
   setError('Job access expired. Monitoring stopped. The migration may still be running.');
  }
  const t=window.setInterval(async()=>{
   if(expires&&Date.now()>=expires){expire();return}if(polling)return;polling=true;
   try{const response=await fetch(jobEndpoint+'/jobs/'+job.id,{headers:{Authorization:'Bearer '+readKey},cache:'no-store',redirect:'error',signal:controller.signal});if(controller.signal.aborted)return;if([401,403,404,410].includes(response.status)){expire();return}if(!response.ok)throw Error('Runner connection interrupted.');const snapshot:Job=await response.json();if(!controller.signal.aborted){setJob(snapshot);setError('');}}
   catch(e){if(!controller.signal.aborted)setError(e instanceof Error?e.message:'Connection interrupted.');}
   finally{polling=false;}
  },1800);
  return()=>{window.clearInterval(t);controller.abort();};
 },[job?.id,active,jobEndpoint,readKey,expires]);
 async function check(){let failure='Check API URL';setChecking(true);setConnected(false);setExternalReady(false);setError('');try{
  if(!endpoint)throw Error('Enter the live runner API address first.');
  if(endpoint!=='/api'&&!endpoint.startsWith('https://')&&!/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?\/api$/.test(endpoint))throw Error('Use an HTTPS API address.');
  failure='Runner offline';const response=await fetch(endpoint+'/health',{cache:'no-store',signal:AbortSignal.timeout(5000)});
  if(response.ok||response.status<500)failure='Execution unavailable';if(!response.ok)throw Error('Live runner did not respond successfully.');
  const health=await response.json();
  if(!health.ready)throw Error('Live execution is unavailable. Ask the owner to open a demonstration window.');
  setExternalReady(health.externalReady===true);setConnected(true);
 }catch(e){setConnection(failure);setConnected(false);setExternalReady(false);setError(e instanceof Error?e.message:'Runner unavailable.');}finally{setChecking(false);}}
 async function start(){setBusy(true);setError('');try{
  if(external&&(!externalReady||!externalInputValid))throw Error('External execution is unavailable or the approved scope is incomplete.');
  const request=external?{repositoryType:'external',repositoryUrl,commitSha,mode:'openrewrite-only',maxRetries:0}:{repository:repo,mode,maxRetries:mode==='openrewrite-only'?0:retries};
  const response=await fetch(endpoint+'/jobs',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+key},redirect:'error',cache:'no-store',body:JSON.stringify(request)});
  if(!response.ok){let message='Unable to start migration ('+response.status+').';try{message=(await response.json()).message||message;}catch{}throw Error(message);}
  const result:{job:Job;readToken:string;readExpiresAt:string}=await response.json();
  if(!result.job?.id||!result.readToken)throw Error('Runner protocol mismatch. Update the backend before live execution.');
  setExpires(Date.parse(result.readExpiresAt));setJobEndpoint(endpoint);setReadKey(result.readToken);setJob(result.job);setKey('');
 }catch(e){setError(e instanceof Error?e.message:'Unable to start migration.');}finally{setBusy(false);}}
 async function download(kind:'report'|'source'|'changes'='report'){if(!job||!readKey||!jobEndpoint)return;try{
  const r=await fetch(jobEndpoint+'/jobs/'+job.id+(kind==='report'?'/report':'/artifacts/'+kind),{headers:{Authorization:'Bearer '+readKey},cache:'no-store',redirect:'error'});if(!r.ok)throw Error('Artifact is not available.');
  const url=URL.createObjectURL(await r.blob()),a=document.createElement('a');a.href=url;a.download=kind==='report'?'migration-report.html':kind==='source'?'migrated-source.zip':'changes.txt';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
 }catch(e){setError(e instanceof Error?e.message:'Download failed.');}}
 const archive=runMode==='archive';
 const locked=!!active||busy;
 const runner=active&&error?'Connection interrupted':checking?'Checking runner':connected?'Runner connected':connection;
 const displayMode=archive?mode:job?.mode??(external?'openrewrite-only':mode);
 const displayRepo=!archive&&job?(repos.find(r=>r.id===job.repository)?.name||job.repository):external?(repositoryUrl||'Public GitHub repository'):selectedRepo.name;
 const strategy=modes.find(m=>m.id===displayMode)?.name;
 const ended=stage>=walkthroughEnd;
 const completed=archive?ended&&selected.status==='COMPLETED':job?.status==='COMPLETED';
 const status=archive?(ended?selected.status:playing?'SIMULATING':stage?'PAUSED':'ARCHIVED'):job?.status||'NO_JOB';
 const pointer=archive?(ended?route[route.length-1].i:route[stage-1]?.i??-1):activeStage;
 const output=archive?[
  ...route.slice(0,stage).map(({name,detail})=>'[SIM · '+name+'] '+detail),
  ...(ended?['[RECORDED · '+selected.status+'] '+selected.note]:[])
 ]:logs;
 const unavailable=!connected&&!checking&&connection!=='Not checked';
 const pet=repo==='spring-petclinic'&&mode==='hybrid';
 const artifacts=[
  {kind:'report',label:'Migration report',detail:'HTML report',available:job?.reportAvailable},
  {kind:'source',label:'Migrated source',detail:'ZIP archive',available:job?.sourceAvailable},
  {kind:'changes',label:'Change manifest',detail:'File paths and hashes',available:job?.changesAvailable}
 ] as const;
 const resultClass=status==='COMPLETED'?'passed':status==='NEEDS_HUMAN_REVIEW'?'review':'failed';
 return <div className="shell">
  <aside className="sidebar">
   <button className="brand" onClick={()=>nav('Overview')}><img src={base+'mark.svg'} alt=""/><span>modernizer<span className="brand-dot">.</span><small>JAVA MIGRATION</small></span></button>
   <nav aria-label="Main navigation">{views.map(v=><button key={v} aria-current={view===v?'page':undefined} className={view===v?'nav active':'nav'} onClick={()=>nav(v)}>{v}<span className="nav-indicator"/></button>)}</nav>
   <div className="sidebar-foot"><div className="system-label"><span className="dot"/>Archive available</div><span>Java 8 → Java 21</span><a href={source} target="_blank" rel="noreferrer"><Icon name="github"/> Source repository <Icon name="arrow"/></a></div>
  </aside>
  <main key={view}>
   <header className="topbar"><span>Migration engineering <span className="breadcrumb">/ {view}</span></span></header>
   {view==='Overview'&&<>
    <section className="hero">
     <div className="hero-copy"><div className="techline"><span className="hex"/>JAVA 8 <span className="line"/> JAVA 21</div><h1>Old code.<br/>New life<span>.</span></h1><p>Migrate Java 8 applications to Java 21 with OpenRewrite, AI-assisted repairs and isolated tests. Review the changes in a migration report.</p><div className="actions"><button className="primary" onClick={()=>nav('Workbench')}>Open workbench <Icon name="arrow"/></button><button className="secondary" onClick={()=>nav('Benchmarks')}>Explore benchmarks</button></div></div>
     <div className="migration-visual" role="button" tabIndex={0} aria-label="Replay illustrative Java 8 to Java 21 migration" onClick={()=>setDemo(x=>x+1)} onKeyDown={e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();setDemo(x=>x+1)}}}><React.Fragment key={demo}>
      <div className="visual-top"><span><Icon name="branch"/> migration / pom.xml</span><span>↻ REPLAY DIFF</span></div>
      <div className="code-caption">BEFORE <span>Legacy stack</span></div>
      <div className="diff old"><span>08</span><code>− &lt;java.version&gt;1.8&lt;/java.version&gt;</code><span>09</span><code>− &lt;version&gt;2.7.3&lt;/version&gt;</code></div>
      <div className="transition"><span>Refactor</span><b>↓</b><span>Repair</span><b>↓</b><span>Verify</span></div>
      <div className="code-caption">AFTER <span>Target stack</span></div>
      <div className="diff new"><span>08</span><code>+ &lt;java.version&gt;21&lt;/java.version&gt;</code><span>09</span><code>+ &lt;version&gt;3.4.x&lt;/version&gt;</code></div>
      <div className="build-progress" aria-hidden="true"/><div className="visual-footer"><span><i/> PetClinic · archived hybrid run</span><strong>41 / 41 tests</strong></div></React.Fragment>
     </div>
    </section>
    <OverviewDetails onBenchmarks={()=>nav('Benchmarks')} onArchitecture={()=>nav('Architecture')}/>
   </>}
   {view==='Workbench'&&<section className="section workspace bench">
 <div className="page-title"><h1>Migration workbench<span>.</span></h1>
 <p>Explore a recorded migration or run one on the private runner.</p></div>
 <div className="bench-bar">
  <div className="switch" role="group" aria-label="Run mode">
   <button aria-pressed={archive} className={archive?'selected':''} onClick={()=>setRunMode('archive')}>Archived walkthrough</button>
   <button aria-pressed={!archive} className={!archive?'selected':''} onClick={()=>setRunMode('live')}>Live execution</button>
  </div>
  <button className={'runner-state '+(connected?'ok':connection==='Runner offline'?'bad':unavailable?'warn':'')} onClick={check} disabled={checking||locked} title="Check runner connection"><i/>{runner} ↻</button>
 </div>
 {!archive&&unavailable&&!active&&<div className="offline">
  <h3>Live runner currently unavailable</h3>
  <p>{connection==='Runner offline'?'The runner could not be reached.':'The runner is not accepting migrations.'} The owner starts the Azure environment for scheduled demos. All {results.length} archived runs remain available.</p>
  <button className="secondary" onClick={()=>setRunMode('archive')}>Explore archived runs</button>
  <button className="text-button" onClick={check}>Retry connection</button>
 </div>}
 <div className="workspace-grid">
  <div className="panel setup">
   <h2>Configure migration</h2>
   {!archive&&<>
    <h3>1. Select repository</h3>
    <label htmlFor="repository-type">Repository type</label>
    <select id="repository-type" disabled={locked} value={repositoryType} onChange={e=>setRepositoryType(e.target.value as 'benchmark'|'external')}>
     <option value="benchmark">Bundled benchmark</option>
     <option value="external">Public GitHub repository</option>
    </select>
   </>}
   {external?<><label htmlFor="repoUrl">GitHub repository URL</label>
    <input id="repoUrl" disabled={locked} value={repositoryUrl} onChange={e=>setRepositoryUrl(e.target.value)} placeholder="https://github.com/owner/repo" maxLength={160}/>
    <label htmlFor="sha">Approved commit SHA</label>
    <input id="sha" value={commitSha} disabled={locked} onChange={e=>setCommitSha(e.target.value)} placeholder="Full 40-character SHA" maxLength={40} autoComplete="off"/>
    {!externalInputValid&&(repositoryUrl||commitSha)&&<p>Enter a public GitHub URL and its full 40-character commit SHA.</p>}
    <details><summary>Compatibility requirements</summary>Single-module Java 8 Maven projects using Spring Boot 2.x. All dependencies must be available in the offline worker. The grant must match this exact commit.</details>
    {connected&&!externalReady&&<div className="notice">This runner only accepts bundled benchmarks.</div>}
   </>:<>
    <label htmlFor="repo">Repository</label>
    <select id="repo" disabled={locked} value={repo} onChange={e=>setRepo(e.target.value)}>
     {repos.map(r=><option key={r.id} value={r.id}>{r.name}</option>)}
    </select>
    <p>{selectedRepo.description}</p>
   </>}
   <h3>{archive?'Strategy':'2. Configure migration'}</h3>
   {external?<div className="locked"><strong>Fixed configuration</strong><p>OpenRewrite only · AI disabled</p><p>Offline worker · No retries</p></div>:
    <div className="choices">{modes.map(m=><button key={m.id} disabled={locked} aria-pressed={mode===m.id} onClick={()=>setMode(m.id)}>
    <Icon name={m.id==='hybrid'?'branch':m.id==='llm-only'?'terminal':'play'}/> {m.name} {m.id==='hybrid'&&<em>Recommended</em>}<small>{m.description}</small></button>)}</div>}
   {archive?<><p className="notice">The timeline and console simulate the process. Results come from the archived benchmark.</p>
    <button className="primary full" onClick={()=>{if(playing){setPlaying(false);return}if(!stage||ended){setStage(1);setReplay(v=>v+1)}setPlaying(true);if(window.matchMedia('(max-width:1050px)').matches)document.getElementById('pipeline')?.scrollIntoView({block:'start'})}}>{playing?'Pause walkthrough':ended?'Replay walkthrough':stage?'Resume walkthrough':'Play walkthrough'}</button>
    <button className="secondary full" onClick={()=>{setPlaying(false);setStage(walkthroughEnd);document.getElementById('outcome')?.scrollIntoView({block:'center'})}}>Show recorded outcome</button>
   </>:<>
    {!external&&mode!=='openrewrite-only'&&<><label htmlFor="retries">Maximum repair attempts</label><select id="retries" value={retries} disabled={locked} onChange={e=>setRetries(Number(e.target.value))}>{[0,1,2,3].map(n=><option key={n}>{n}</option>)}</select></>}
    <h3>3. Authorize execution</h3>
    <details><summary>Advanced settings</summary><label htmlFor="endpoint">Runner API URL</label><input id="endpoint" placeholder="https://runner.example/api" value={api} disabled={locked||checking} onChange={e=>setApi(e.target.value)}/></details>
    <button className="secondary full" disabled={locked||checking} onClick={check}>{checking?'Connecting…':connected?'Recheck connection':'Check runner connection'}</button>
    <label htmlFor="key">Single-use migration key</label><input id="key" type="password" value={key} disabled={locked||!connected||(external&&!externalReady)} autoComplete="off" onChange={e=>setKey(e.target.value)} placeholder="One-run key from administrator"/>
    <p>Use a fresh key matching the repository, strategy and retry limit.{external||mode==='openrewrite-only'?' OpenRewrite uses zero retries.':''}</p>
    <button disabled={!connected||!key.trim()||checking||locked||(external&&(!externalReady||!externalInputValid))} onClick={start} className="primary full">{active?'Migration running':busy?'Starting…':'Start migration'}</button>
   </>}
   {!archive&&error&&<div className="notice" role="alert">{error}</div>}
  </div>
  <div className="bench-monitor" id="pipeline">
   <div className="panel">
    <div className="monitor-head"><h2>{archive?'Archived walkthrough':'Live pipeline'}</h2><span className={'pill '+(completed?'passed':playing&&archive||!archive&&active?'running':archive?ended?resultClass:'':job?resultClass:'')}>{statusText(status)}</span></div>
    <p>{displayRepo} · {strategy}{!archive&&job&&status!=='ACCESS_EXPIRED'&&<> · <Elapsed start={job.startedAt} end={job.finishedAt}/></>}</p>
    {pointer>=0&&<small className="step-count">{archive?'Simulated stage':'Stage'} {pointer+1} of {stages.length}</small>}
    {!archive&&job&&<div className="job-code"><code>{job.id}</code><button className="text-button" onClick={async()=>{try{await navigator.clipboard.writeText(job.id);setCopyText('Copied')}catch{setCopyText('Select ID manually')}setTimeout(()=>setCopyText('Copy ID'),2000)}}>{copyText}</button></div>}
    <Pipeline stopped={archive?ended:!active} mode={displayMode} index={pointer} finished={completed} running={archive?playing:!!active} archive={archive}/>
   </div>
   <Output key={archive?repo+mode+replay:job?.id||'waiting'} lines={output} archive={archive} empty={archive?'Play the walkthrough to see simulated steps.':job?'Waiting for runner output…':'Start a migration to see live output.'}/>
  </div>
 </div>
 {archive?<section id="outcome" className={'panel receipt '+(selected.status==='COMPLETED'?'passed':selected.status==='NEEDS_HUMAN_REVIEW'?'review':'failed')}>
  <div className="eyebrow">Recorded outcome · {selectedRepo.name} · {strategy}</div>
  <h2>{selected.status==='COMPLETED'?'Migration completed':selected.status==='NEEDS_HUMAN_REVIEW'?'Human review required':selected.status==='TIMEOUT'?'Migration timed out':'Migration interrupted'}</h2>
  <p>{selected.note}</p>
  <div className="case-results">{[[selected.tests,'Tests'],[selected.time,'Duration (mm:ss)'],[fmt(selected.tokens),'AI tokens'],[fmt(selected.retries),'Repair retries']].map(([v,l])=><div key={l}><strong>{v}</strong>{l}</div>)}</div>
  <div className="actions">{pet&&<a className="primary" href={base+'reports/petclinic-hybrid.html'} target="_blank" rel="noreferrer">View report <Icon name="arrow"/></a>}
  <button className="secondary" onClick={()=>{setFilter(repo);nav('Benchmarks')}}>Compare strategies <Icon name="arrow"/></button></div>
 </section>:job&&!active&&status!=='ACCESS_EXPIRED'&&<section className={'panel receipt '+resultClass}>
  <div className="eyebrow">Live outcome · {displayRepo} · {strategy}</div>
  <h2>{statusText(job.status)}</h2>
  <p>Elapsed time · <Elapsed start={job.startedAt} end={job.finishedAt}/>{!completed&&' · See runner output for details.'}</p>
  {artifacts.some(a=>a.available)&&<><h3>Available downloads</h3><div className="downloads">{artifacts.filter(a=>a.available).map(a=>
   <button className="secondary" key={a.kind} onClick={()=>download(a.kind)}><Icon name="download"/><span>{a.label}<small>{a.detail}</small></span></button>)}</div></>}
 </section>}
</section>}
 {view==='Benchmarks'&&<Benchmarks initialRepo={filter} notes={source+'/blob/main/docs/BENCHMARK_RESULTS.md'} replay={r=>{
   setRepo(r.repo);setMode(r.mode);setRunMode('archive');setPlaying(false);setStage(0);nav('Workbench');
  }}/>}
   {view==='Architecture'&&<Architecture/>}
   {showTop&&<button className="back-top" aria-label="Back to top" onClick={()=>window.scrollTo(0,0)}>↑</button>}
   <footer><span>Legacy Java Modernizer · Java 8 → Java 21</span><div className="contributors">
     Contributors
     {['anshhgottacode','priyankap-08'].map(handle => (
      <a key={handle} href={`https://github.com/${handle}`} target="_blank" rel="noopener noreferrer" title={`@${handle}`}>
       <img src={`https://github.com/${handle}.png?size=80`} width="32" height="32" alt={`@${handle} on GitHub`}/>
      </a>
     ))}
    </div></footer>
  </main>
 </div>;
}
createRoot(document.getElementById('root')!).render(<React.StrictMode><App/></React.StrictMode>);
