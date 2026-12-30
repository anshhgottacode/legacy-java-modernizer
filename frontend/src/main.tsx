import React, {useEffect, useMemo, useState} from 'react';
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
function Status({status}:{status:string}){return <span className={'status '+(status==='COMPLETED'?'success':status==='RUNNING'||status==='QUEUED'?'running':'warning')}><i/>{statusText(status)}</span>}
function App(){
 const [view,setView]=useState<View>('Overview');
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
 const walkthroughEnd=selected.status==='COMPLETED'?stages.length:selected.status==='TIMEOUT'?4:5;
 const selectedRepo=repos.find(x=>x.id===repo)!;
 const active=job && ['QUEUED','RUNNING'].includes(job.status);
 const external=runMode==='live'&&repositoryType==='external';
 const externalName=repositoryUrl.replace(/\/$/,'').split('/').pop()?.toLowerCase();
 const externalInputValid=!!externalName&&externalName!=='.'&&externalName!=='..'&&!externalName.endsWith('.git')&&/^https:\/\/github\.com\/[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,37}[a-zA-Z0-9])?\/[a-zA-Z0-9_.-]{1,100}\/?$/.test(repositoryUrl)&&/^[0-9a-fA-F]{40}$/.test(commitSha)&&!/^0{40}$/.test(commitSha);
 const endpoint=api.trim().replace(/\/$/,'');
 const nav=(v:View)=>{setView(v);window.scrollTo({top:0,behavior:'instant'});};
 const activeStage=job?stages.findIndex(s=>s.id===job.stage):-1;
 const logs=job?.logs||[];
 const rows=useMemo(()=>results.filter(r=>filter==='all'||r.repo===filter),[filter]);
 useEffect(()=>{if(!playing)return;const t=window.setInterval(()=>setStage(s=>{
  if(s>=walkthroughEnd){setPlaying(false);return s;}return s+1;
 }),850);return()=>window.clearInterval(t);},[playing,walkthroughEnd]);
 useEffect(()=>{setPlaying(false);setStage(0);},[repo,mode,runMode]);
 useEffect(()=>{setConnected(false);setExternalReady(false);setKey('');},[api]);
 useEffect(()=>{setKey('');setError('');},[repositoryType,repositoryUrl,commitSha]);
 useEffect(()=>{if(external){setMode('openrewrite-only');setRetries(0);}},[external]);
 useEffect(()=>{if(!job||!active||!jobEndpoint||!readKey)return;
  const controller=new AbortController();let polling=false;
  const t=window.setInterval(async()=>{
   if(polling)return;polling=true;
   try{const response=await fetch(jobEndpoint+'/jobs/'+job.id,{headers:{Authorization:'Bearer '+readKey},cache:'no-store',redirect:'error',signal:controller.signal});if(!response.ok)throw Error('Job access expired or runner connection interrupted.');const snapshot:Job=await response.json();if(!controller.signal.aborted){setJob(snapshot);setError('');}}
   catch(e){if(!controller.signal.aborted)setError(e instanceof Error?e.message:'Connection interrupted.');}
   finally{polling=false;}
  },1800);
  return()=>{window.clearInterval(t);controller.abort();};
 },[job?.id,active,jobEndpoint,readKey]);
 async function check(){setChecking(true);setError('');try{
  if(!endpoint)throw Error('Enter the live runner API address first.');
  if(endpoint!=='/api'&&!endpoint.startsWith('https://')&&!/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?\/api$/.test(endpoint))throw Error('Use an HTTPS API address.');
  const response=await fetch(endpoint+'/health',{cache:'no-store',signal:AbortSignal.timeout(5000)});
  if(!response.ok)throw Error('Live runner did not respond successfully.');
  const health=await response.json();
  if(!health.ready)throw Error('Live execution is unavailable. Ask the owner to open a demonstration window.');
  setExternalReady(health.externalReady===true);setConnected(true);
 }catch(e){setConnected(false);setExternalReady(false);setError(e instanceof Error?e.message:'Runner unavailable.');}finally{setChecking(false);}}
 async function start(){setBusy(true);setError('');try{
  if(external&&(!externalReady||!externalInputValid))throw Error('External execution is unavailable or the approved scope is incomplete.');
  const request=external?{repositoryType:'external',repositoryUrl,commitSha,mode:'openrewrite-only',maxRetries:0}:{repository:repo,mode,maxRetries:retries};
  const response=await fetch(endpoint+'/jobs',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+key},redirect:'error',cache:'no-store',body:JSON.stringify(request)});
  if(!response.ok){let message='Unable to start migration ('+response.status+').';try{message=(await response.json()).message||message;}catch{}throw Error(message);}
  const result:{job:Job;readToken:string;readExpiresAt:string}=await response.json();
  if(!result.job?.id||!result.readToken)throw Error('Runner protocol mismatch. Update the backend before live execution.');
  setJobEndpoint(endpoint);setReadKey(result.readToken);setJob(result.job);setKey('');
 }catch(e){setError(e instanceof Error?e.message:'Unable to start migration.');}finally{setBusy(false);}}
 async function download(kind:'report'|'source'|'changes'='report'){if(!job||!readKey||!jobEndpoint)return;try{
  const r=await fetch(jobEndpoint+'/jobs/'+job.id+(kind==='report'?'/report':'/artifacts/'+kind),{headers:{Authorization:'Bearer '+readKey},cache:'no-store',redirect:'error'});if(!r.ok)throw Error('Artifact is not available.');
  const url=URL.createObjectURL(await r.blob()),a=document.createElement('a');a.href=url;a.download=kind==='report'?'migration-report.html':kind==='source'?'migrated-source.zip':'changes.txt';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
 }catch(e){setError(e instanceof Error?e.message:'Download failed.');}}
 const archiveStatus=stage>=walkthroughEnd?selected.status:'ARCHIVED';
 const effectiveStatus=runMode==='live'?job?.status||(external&&!externalReady?'UNAVAILABLE':'READY'):archiveStatus;
 return <div className="shell">
  <aside className="sidebar">
   <button className="brand" onClick={()=>nav('Overview')}><img src={base+'mark.svg'} alt=""/><span>modernizer<span className="brand-dot">.</span><small>JAVA MIGRATION</small></span></button>
   <nav aria-label="Main navigation">{(['Overview','Workbench','Benchmarks','Architecture'] as View[]).map(v=><button key={v} className={view===v?'nav active':'nav'} onClick={()=>nav(v)}>{v}<span className="nav-indicator"/></button>)}</nav>
   <div className="sidebar-foot"><div className="system-label"><span className="dot"/>Archive available</div><span>Java 8 → Java 21</span><a href={source} target="_blank" rel="noreferrer"><Icon name="github"/> Source repository <Icon name="arrow"/></a></div>
  </aside>
  <main>
   <header className="topbar"><span>Migration engineering <span className="breadcrumb">/ {view}</span></span><span className="top-right"><button className="text-button" onClick={()=>nav('Workbench')}>Open workbench <Icon name="arrow"/></button></span></header>
   {view==='Overview'&&<>
    <section className="hero">
     <div className="hero-copy"><div className="techline"><span className="hex"/>JAVA 8 <span className="line"/> JAVA 21</div><h1>Old code.<br/>New life<span>.</span></h1><p>Modernize legacy Java applications with a verifiable pipeline: deterministic refactoring, agent-guided repair and isolated test execution.</p><div className="actions"><button className="primary" onClick={()=>nav('Workbench')}>Open workbench <Icon name="arrow"/></button><button className="secondary" onClick={()=>nav('Benchmarks')}>Explore benchmark results</button></div></div>
     <div className="migration-visual" aria-label="Illustrative migration from Java 8 and Spring Boot 2.7 to Java 21 and Spring Boot 3.4">
      <div className="visual-top"><span><Icon name="branch"/> migration / pom.xml</span><span>ILLUSTRATIVE DIFF</span></div>
      <div className="code-caption">BEFORE <span>Legacy stack</span></div>
      <div className="diff old"><span>08</span><code>− &lt;java.version&gt;1.8&lt;/java.version&gt;</code><span>09</span><code>− &lt;version&gt;2.7.3&lt;/version&gt;</code></div>
      <div className="transition"><span>OpenRewrite</span><b>↓</b><span>Repair & verify</span></div>
      <div className="code-caption">AFTER <span>Target stack</span></div>
      <div className="diff new"><span>08</span><code>+ &lt;java.version&gt;21&lt;/java.version&gt;</code><span>09</span><code>+ &lt;version&gt;3.4.x&lt;/version&gt;</code></div>
      <div className="visual-footer"><span><i/> PetClinic · archived hybrid run</span><strong>41 / 41 tests</strong></div>
     </div>
    </section>
    <section className="metrics-strip" aria-label="Archived PetClinic benchmark metrics"><div><strong>41<span>/41</span></strong><p>Tests preserved</p></div><div><strong>42<span>%</span></strong><p>Shorter Maven build</p></div><div><strong>4,292</strong><p>Tokens used</p></div><div><strong>0</strong><p>Repair retries</p></div></section>
    <section className="section"><div className="section-heading"><div><h2>One migration, seven stages.</h2><p>Trace the existing engine from source scan to a reviewed report.</p></div><button className="text-button" onClick={()=>nav('Architecture')}>How it works <Icon name="arrow"/></button></div><div className="pipeline-overview">{stages.map((s,i)=><button key={s.id} onClick={()=>nav('Architecture')}><span className="step-num">{String(i+1).padStart(2,'0')}</span><strong>{s.name}</strong></button>)}</div></section>
    <section className="evidence section"><div><div className="eyebrow">VERIFIED CASE STUDY</div><h2>Spring PetClinic</h2><p>Java 8 / Spring Boot 2.7.3 to Java 21 / Spring Boot 3.4.x. Real GitHub pull request, original migration report and all 12 benchmark runs available.</p></div><div className="evidence-links"><a href={base+'reports/petclinic-hybrid.html'} target="_blank" rel="noreferrer">View archived report <Icon name="arrow"/></a><a href={demoPR} target="_blank" rel="noreferrer">View actual pull request <Icon name="arrow"/></a></div></section>
   </>}
   {view==='Workbench'&&<section className="section workspace"><div className="page-title"><h1>Migration workbench<span>.</span></h1><p>Explore an archived run or connect to the private live runner.</p></div>
    <div className="switch" role="group" aria-label="Run mode"><button className={runMode==='archive'?'selected':''} onClick={()=>setRunMode('archive')}>Archived walkthrough</button><button className={runMode==='live'?'selected':''} onClick={()=>setRunMode('live')}>Live execution</button></div>
    <div className="workspace-grid"><div className="panel setup"><h2>Configure migration</h2>{runMode==='live'&&<><label htmlFor="repository-type">Repository type</label><select id="repository-type" value={repositoryType} disabled={!!active||busy} onChange={e=>setRepositoryType(e.target.value as 'benchmark'|'external')}><option value="benchmark">Bundled benchmark</option><option value="external">Public GitHub repository</option></select></>}
    {external?<><label htmlFor="repository-url">GitHub repository URL</label><input id="repository-url" value={repositoryUrl} disabled={!!active||busy} onChange={e=>setRepositoryUrl(e.target.value)} placeholder="https://github.com/owner/repository" maxLength={160}/><label htmlFor="commit-sha">Approved commit SHA</label><input id="commit-sha" value={commitSha} disabled={!!active||busy} onChange={e=>setCommitSha(e.target.value)} placeholder="Full 40-character commit SHA" maxLength={40} autoComplete="off"/><p className="subtle">Single-module Java 8 / Spring Boot 2.x Maven repositories. OpenRewrite-only, no AI retries; dependencies must be available offline. Your grant must match the exact commit.</p>{!externalReady&&<div className="notice" role="status">External execution is not enabled on this runner. Bundled benchmarks remain available.</div>}</>:<><label htmlFor="repo">Repository</label><select id="repo" disabled={!!active||busy} value={repo} onChange={e=>setRepo(e.target.value)}>{repos.map(r=><option key={r.id} value={r.id}>{r.name}</option>)}</select><p className="subtle">{selectedRepo.description}</p></>}<label>Strategy</label><div role="radiogroup" aria-label="Strategy" className="strategy">{modes.map(m=><label key={m.id} className={mode===m.id?'chosen':''}><input type="radio" name="strategy" value={m.id} checked={mode===m.id} disabled={!!active||busy||external} onChange={()=>setMode(m.id)}/><span><strong>{m.name}</strong><small>{m.description}</small></span></label>)}</div>
    {runMode==='archive'?<><div className="notice">Historical results, not a new migration. The walkthrough shows the conceptual route, not a stage-by-stage execution record.</div><button className="primary full" onClick={()=>{setStage(0);setPlaying(true)}} disabled={playing}><Icon name="play"/>{playing?'Walking through…':'Play walkthrough'}</button><button className="secondary full" onClick={()=>{setPlaying(false);setStage(walkthroughEnd)}}>Show recorded outcome</button></>:<>
     <label htmlFor="endpoint">Runner API URL</label><input id="endpoint" placeholder="https://runner.example/api" value={api} disabled={!!active||busy||checking} onChange={e=>setApi(e.target.value)}/><label htmlFor="key">Single-use migration key</label><input id="key" type="password" value={key} disabled={!!active||busy||(external&&!externalReady)} autoComplete="off" onChange={e=>setKey(e.target.value)} placeholder="One-run key from administrator"/><label htmlFor="retries">Maximum repair attempts</label><select id="retries" value={external?0:retries} disabled={!!active||busy||external} onChange={e=>setRetries(Number(e.target.value))}>{[0,1,2,3].map(n=><option key={n}>{n}</option>)}</select><button className="secondary full" onClick={check} disabled={checking||!!active||busy}>{checking?'Connecting…':connected?'Runner connected':'Check runner connection'}</button><button className="primary full" disabled={!connected||!key||checking||busy||!!active||(external&&(!externalReady||!externalInputValid))} onClick={start}><Icon name="play"/>{active?'Migration running':busy?'Starting…':'Start live migration'}</button><p className="subtle">The key must match the repository, commit (for external repositories), strategy and repair attempts approved by your administrator. A new key is needed for every run.</p></>}
    </div><div className="panel monitor"><div className="monitor-head"><div><h2>{runMode==='archive'?'Archived pipeline':'Live pipeline'}</h2><p>{runMode==='live'&&job?(repos.find(r=>r.id===job.repository)?.name||job.repository):external?(repositoryUrl||'Public GitHub repository'):selectedRepo.name}</p></div><Status status={effectiveStatus}/></div>
     <div className="stage-list">{stages.map((s,i)=>{const pointer=runMode==='archive'?stage:activeStage;const done=runMode==='archive'?i<pointer&&selected.status==='COMPLETED':!!job&&(i<pointer||job.status==='COMPLETED');return <div key={s.id} className={'stage '+(done?'done':i===pointer?'current':'')}><span className="step-circle">{done?<Icon name="check"/>:String(i+1).padStart(2,'0')}</span><div><strong>{s.name}</strong><p>{s.detail}</p></div></div>})}</div>
     {runMode==='archive'?<div className="outcome"><div className="monitor-head"><h3>Recorded outcome</h3><Status status={selected.status}/></div><div className="outcome-metrics"><div><small>Tests</small><strong>{selected.tests}</strong></div><div><small>Wall time</small><strong>{selected.time}</strong></div><div><small>AI tokens</small><strong>{fmt(selected.tokens)}</strong></div></div><p>{selected.note}</p>{repo==='spring-petclinic'&&mode==='hybrid'&&<a className="text-button" href={base+'reports/petclinic-hybrid.html'} target="_blank" rel="noreferrer"><Icon name="download"/> Original report</a>}</div>:<div className="outcome"><div className="monitor-head"><h3><Icon name="terminal"/> Runner output</h3>{job?.reportAvailable&&<button className="text-button" onClick={()=>download()}><Icon name="download"/> Report</button>}{job?.sourceAvailable&&<button className="text-button" onClick={()=>download('source')}><Icon name="download"/> Source ZIP</button>}{job?.changesAvailable&&<button className="text-button" onClick={()=>download('changes')}><Icon name="download"/> Changes</button>}</div><pre className="terminal" aria-live="polite">{logs.length?logs.join('\n'):external&&!externalReady?'External execution is not available on this runner.':'Waiting for a live migration. Connect the runner to begin.'}</pre></div>}
    {error&&runMode==='live'&&<div role="alert" className="error">{error}</div>}</div></div></section>}
   {view==='Benchmarks'&&<section className="section"><div className="page-title"><h1>Evidence, not promises<span>.</span></h1><p>12 archived runs across four repositories and three migration strategies. Failures are shown alongside successes.</p></div><div className="bench-summary"><div><strong>4</strong><span>Legacy repositories</span></div><div><strong>3</strong><span>Migration strategies</span></div><div><strong>12</strong><span>Recorded runs</span></div></div><div className="panel benchmark"><div className="monitor-head"><div><h2>Run comparison</h2><p>Original local Ollama benchmark · Java 8 → 21</p></div><select aria-label="Filter repository" value={filter} onChange={e=>setFilter(e.target.value)}><option value="all">All repositories</option>{repos.map(r=><option key={r.id} value={r.id}>{r.name}</option>)}</select></div><div className="table-scroll"><table><thead><tr><th>Repository</th><th>Mode</th><th>Tests</th><th>Time</th><th>AI tokens</th><th>Outcome</th></tr></thead><tbody>{rows.map(r=><tr key={r.repo+r.mode}><td>{repos.find(x=>x.id===r.repo)?.name}</td><td><button className="table-link" onClick={()=>{setRepo(r.repo);setMode(r.mode);setRunMode('archive');nav('Workbench')}}>{modes.find(x=>x.id===r.mode)?.name}</button></td><td>{r.tests}</td><td>{r.time}</td><td>{fmt(r.tokens)}</td><td><Status status={r.status}/></td></tr>)}</tbody></table></div><p className="subtle">Source: Week 8 benchmark results. Counts follow the project metric collector; PetClinic had one pre-existing disabled test. Dashes indicate data not recorded. Historical failures remain visible even where later fixes were made.</p></div><div className="evidence section"><div><h2>Hybrid reduced inference load.</h2><p>On Employee CRUD, token use fell 25% versus AI-only. On JDK 8 APIs, it fell 23%. Neither run achieved a complete migration.</p></div><a className="secondary" href={source+'/blob/main/docs/BENCHMARK_RESULTS.md'} target="_blank" rel="noreferrer">Full experimental notes <Icon name="arrow"/></a></div></section>}
   {view==='Architecture'&&<section className="section"><div className="page-title"><h1>Built to verify<span>.</span></h1><p>Deterministic transformations first. Bounded agent repair when required. Evidence before approval.</p></div><div className="arch-list">{stages.map((s,i)=><article key={s.id}><span className="arch-number">{String(i+1).padStart(2,'0')}</span><div><h2>{s.name}</h2><p>{s.detail}</p></div><span className="tech-tag">{['JavaParser','Docker · JDK 8','Spring AI · Ollama','OpenRewrite','Docker · JDK 21','AST integrity','Thymeleaf'][i]}</span></article>)}</div><div className="panel deployment"><h2>Deployment boundary</h2><p>The public site is independent of the on-demand live runner. Bundled benchmarks use the original CLI. The owner can opt into a separate, network-disabled worker for pinned public Maven repositories; the owner or delegated co-admin issues exact repository-and-commit-scoped grants. External output is untrusted and downloaded as validated source, a change manifest and a sanitized report.</p><p>Live mode remains unavailable until the backend starts and the owner opens an execution window. No results are simulated as live.</p></div></section>}
   <footer><span>Legacy Java Modernizer · Java 8 → Java 21</span><a href={source} target="_blank" rel="noreferrer">Source on GitHub <Icon name="arrow"/></a></footer>
  </main>
 </div>;
}
createRoot(document.getElementById('root')!).render(<React.StrictMode><App/></React.StrictMode>);
