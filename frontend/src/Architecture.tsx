import {useEffect,useState} from 'react';
import {modes,type Mode} from './data';
import './architecture.css';

const steps=[
 ['Scan','JavaParser','MigrationManifest','Read Java sources and the Maven build file. Record migration issues, dependencies and the existing test structure.'],
 ['Baseline','Maven · JDK 8','TestRunResult','Run the original tests on Java 8. The result gives the reviewer a starting point for comparing the migrated project.'],
 ['Plan','Spring AI · Ollama','MigrationPlan','Turn the scan into an ordered list of changes. The planner distinguishes routine upgrades from changes that need application context.'],
 ['Transform','OpenRewrite','Edited workspace','Apply version, dependency and source recipes in the working copy. Save the changes with Git so later repairs can be compared.']
];
const modules={
 cli:['Command line','Picocli reads the upgrade options. The CLI prepares a working copy, selects the strategy and starts the orchestrator.','UpgradeCommand · UpgradeExecutionService · HtmlReportGenerator','core, agents'],
 agents:['Orchestration','A state machine controls the migration. The planner proposes changes, the repair step uses test failures, and the reviewer decides whether the result can be accepted.','MigrationOrchestratorService · MigrationPlannerAgent · ReviewerAgent','core, scanner, sandbox, refactor, git'],
 scanner:['Source analysis','JavaParser reads source structure. The Maven analyzer checks dependencies. The scanner also records test assertions and disabled tests for later comparison.','JavaParserCodeScanner · PomAnalyzer · AstIntegrityChecker','core'],
 sandbox:['Build and test','Run Maven against the selected JDK. Parse compiler diagnostics and Surefire test reports into a common result that the repair loop can use.','DockerTestRunner · IsolatedWorkerTestRunner · SurefireReportParser','core'],
 refactor:['Code changes','OpenRewrite runs Maven recipes. The AI refactor agent turns a targeted request into a code patch. The selected strategy determines which tools run.','OpenRewriteRunner · AiRefactorAgent · CodePatch','core'],
 git:['Version control','JGit prepares a separate workspace, records changes and restores checkpoints. The CLI can request a pull request after approval.','GitWorkspaceService · GitHubPrService','core'],
 core:['Shared contracts','The engine depends on interfaces for scanning and testing. Shared records let modules exchange findings, plans, results and review decisions without depending on each other’s implementations.','CodeScanner · TestRunner · MigrationManifest · MigrationPlan · TestRunResult · ReviewDecision','None'],
 web:['Job API','Spring Boot checks the single-use grant and starts one migration at a time. The browser uses a job-specific read token to poll status and fetch available files.','MigrationController · DemoAuthorization · MigrationJobs · ExternalWorker','None'],
 frontend:['React workbench','React and TypeScript display archived experiments or submit a live migration. Archived playback uses stored results and simulated steps. Only live jobs call the migration engine.','main.tsx · Workbench.tsx · Benchmarks.tsx · data.ts','Outside Maven']
};
type Module=keyof typeof modules;
const tools:Module[]=['scanner','sandbox','refactor','git'];
function ModuleMap(){
 const [selected,select]=useState<Module>('agents');
 const [title,description,classes,deps]=modules[selected];
 const links:Module[][]=[['frontend','web'],['web','cli'],['cli','agents'],['cli','core'],['agents','core'],...tools.flatMap((id):Module[][]=>[['agents',id],[id,'core']])];
 function node(id:Module){
  return <button key={id} className={id!==selected&&links.some(pair=>pair.includes(id)&&pair.includes(selected))?'linked-module':undefined} aria-pressed={selected===id} onClick={()=>select(id)}>{id==='frontend'?'React UI':id==='cli'?'CLI':id[0].toUpperCase()+id.slice(1)}</button>
 }
 return <section className="arch-block">
  <div className="eyebrow">03 / Codebase</div>
  <h2>Where the code lives</h2>
  <p>One React frontend and eight Java modules. Select a component to highlight its connections and see which classes to read first.</p>
  <div className="module-layout">
   <div className="module-tree" role="group" aria-label="Project components">
    <div className="entry-row">{node('frontend')}<span>HTTP →</span>{node('web')}<span>Launch →</span>{node('cli')}</div>
    <div className="tree-line">↓</div>
    {node('agents')}
    <div className="fan" aria-hidden="true"/>
    <div className="tool-row">{tools.map(node)}</div>
    <div className="fan reversed" aria-hidden="true"/>
    {node('core')}
   </div>
   <div className="module-note" aria-live="polite">
    <code>{selected==='frontend'?selected:'modernizer-'+selected}</code>
    <h3>{title}</h3><p>{description}</p>
    <h4>Start here</h4><code>{classes}</code>
    <h4>Direct project dependencies</h4><p>{deps}</p>
   </div>
  </div>
  <details><summary>How do the modules connect?</summary><p>The top row shows a live request. The web API launches a CLI process. A developer can also start the CLI directly. Below it, the agents module coordinates four tools. All four share core contracts, which the CLI and agents also use directly.</p></details>
 </section>
}

function MigrationOverview({jump}:{jump:(step:number)=>void}){
 const [large,setLarge]=useState(false);
 useEffect(()=>{
  if(!large)return;
  const close=(e:KeyboardEvent)=>{if(e.key==='Escape')setLarge(false)};
  document.addEventListener('keydown',close);
  return ()=>document.removeEventListener('keydown',close);
 },[large]);
 function visit(i:number){setLarge(false);jump(i)}
 function node(x:number,y:number,label:string,step:number,kind='process',w=180){
  const diamond=kind==='decision';
  return <g transform={'translate('+x+' '+y+')'} className={'flow-node '+kind} role="button" tabIndex={0} aria-label={label.replace('|',' ')}
   onClick={()=>visit(step)} onKeyDown={e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();visit(step)}}}>
   {diamond?<path d="M0 -46 L88 0 0 46 -88 0Z"/>:<rect x={-w/2} y="-24" width={w} height="48" rx={kind==='terminal'?24:5}/>}
   {label.split('|').map((s,i)=><text key={s} y={label.includes('|')?i*17-3:5}>{s}</text>)}
  </g>
 }
 return <figure className={'migration-map'+(large?' enlarged':'')} aria-label="Hybrid migration flow">
  <figcaption>Hybrid migration <button className="text-button" aria-expanded={large} onClick={()=>setLarge(!large)}>{large?'Close ×':'Fullscreen ↗'}</button></figcaption>
  <svg viewBox="0 0 560 574" role="group" aria-label="Java 8 to Java 21. Select any step for details.">
   <defs><marker id="tip" markerWidth="7" markerHeight="7" refX="6" refY="3" orient="auto"><path fill="#415360" d="M0 0L6 3L0 6Z"/></marker></defs>
   {['M280 54V78','M280 128V152','M280 202V229','M192 277Q110 277 110 325','M368 277Q450 277 450 325','M22 373Q9 373 9 392V458Q9 471 27 471','M198 373Q275 373 275 471H334','M450 419V445','M119 495Q119 544 187 544','M440 495Q440 544 373 544'].map(d=><path className="flow-link" key={d} d={d} markerEnd="url(#tip)"/>)}
   <path className="flow-link retry" d="M538 373Q552 373 552 351V235Q552 219 531 219H355Q314 219 303 241" markerEnd="url(#tip)"/>
   <g className="edge-text">
    <text x="131" y="270">Pass</text><text x="428" y="270">Fail</text>
    <text x="43" y="430">Yes</text><text x="230" y="403">No</text>
    <text x="481" y="438">No</text>
    <text x="479" y="182">Yes · AI repair</text><text x="479" y="202">and retest</text>
   </g>
   {node(280,30,'Java 8 project|Workbench or CLI',0,'terminal',206)}
   {node(280,104,'Scan + test on Java 8',1,'process',244)}
   {node(280,178,'Plan + apply OpenRewrite',3,'process',244)}
   {node(280,277,'Java 21|tests pass?',4,'decision')}
   {node(110,373,'Review|approved?',5,'decision')}
   {node(450,373,'Can AI|retry?',4,'decision')}
   {node(120,471,'Approved|Optional GitHub PR',6,'good',182)}
   {node(440,471,'Human review|(Blocked or still failing)',6,'good',210)}
   {node(280,544,'HTML report',6,'terminal')}
  </svg>
  <small>Select a step to explore it. Repairs stop at the retry limit or after two consecutive regressions.</small>
 </figure>
}

export function Architecture(){
 const [mode,setMode]=useState<Mode>('hybrid');
 const [step,setStep]=useState(0);
 const ai=mode!=='openrewrite-only';
 const route=steps.map((s,i)=>{
  if(i===2&&!ai)return ['Plan','Built-in rules','MigrationPlan','Use the predefined OpenRewrite plan. No model is called during planning, transformation or review.'];
  if(i===3&&mode==='llm-only')return ['Transform','Spring AI · Ollama','Edited workspace','The model proposes the initial source edits directly. This strategy skips OpenRewrite and limits the size of files sent to the model.'];
  return s;
 });
 const [name,tech,output,detail]=route[step];
 return <section className="section architecture">
  <div className="page-title"><h1>Built to verify<span>.</span></h1>
   <p>Follow a Java 8 project through refactoring, testing and review.</p>
  </div>
  <MigrationOverview jump={i=>{
   setMode('hybrid');
   if(i<4)setStep(i);
   requestAnimationFrame(()=>document.getElementById(i<4?'prepare':i===6?'report':i===5?'review':'verify')?.scrollIntoView({block:'center'}));
  }}/>
  <h2>Explore by strategy</h2>
  <div className="switch" role="group" aria-label="Migration strategy">{modes.map(m=>
   <button key={m.id} aria-pressed={mode===m.id} className={mode===m.id?'selected':''} onClick={()=>{setMode(m.id);setStep(3)}}>{m.name}</button>
  )}</div>
  <section id="prepare" className="arch-start">
   <div className="eyebrow">01 / Prepare and transform</div>
   <h2>From source code to a working copy</h2>
   <p>Start in the live Workbench or run the CLI directly. Both use a separate Git workspace for the migration.</p>
   <div className="path-row" role="group" aria-label="Select a migration step">{route.map(([label,tool],i)=>
    <button key={label} aria-pressed={step===i} onClick={()=>setStep(i)}><strong>{label}</strong><small>{tool}</small></button>
   )}</div>
   <div className="path-note" aria-live="polite"><div><strong>{name}</strong><p>{detail}</p></div><div><span className="eyebrow">Output</span><code>{output}</code></div></div>
  </section>
  <section className="arch-block">
   <div className="eyebrow">02 / Verify and review</div>
   <h2>What happens if the build fails?</h2>
   <p>{ai?'The engine can try a repair, then run the same checks again. Each attempt uses the latest compiler errors or failed tests.':'OpenRewrite runs without AI repairs. A failed build or test goes directly to a developer for review.'}</p>
   <div id="verify" className="decision-map">
    <div className="question"><strong>Does Java 21 compile and pass the tests?</strong><small>Maven build · Surefire test results</small></div>
    <div className="fork" aria-hidden="true"/>
    <div className="branches">
     <div id="review" className="positive">
      <b>Yes ↓</b>
      <div className="decision"><h3>Review the changes</h3>
       <p>Compare test structure with the baseline and check which files changed.{ai?' The model also reviews the diff for changes in behavior.':''}</p>
       <div className="result-lineage">Approved ↓</div>
       <strong>Migration complete</strong>
       <small>Blocking issue → Human review</small>
      </div>
     </div>
     <div className="negative">
      <b>No ↓</b>
      <div className="decision">{ai?<>
       <h3>Repair and retest</h3>
       <p>With attempts left, apply a targeted patch in the workspace, then rerun the Java 21 checks.</p>
       <div className="result-lineage">↺ Back to the build · 3 retries by default</div>
       <strong>Still failing → Human review</strong>
       <small>Two consecutive regressions stop the loop and restore the last stable checkpoint if available.</small>
      </>:<>
       <h3>Stop for human review</h3><p>Keep the compiler errors and test failures for a developer. No AI patch is attempted.</p>
       <div className="result-lineage">0 repair attempts</div><strong>Human review required</strong>
      </>}</div>
     </div>
    </div>
    <div className="fork reversed" aria-hidden="true"/>
    <div id="report" className="report-node"><strong>Migration report</strong><p>The HTML report records the outcome, test results, repair attempts and AI usage. Only an approved CLI run can optionally open a GitHub pull request.</p></div>
   </div>
   <details><summary>How does the reviewer detect weakened tests?</summary><p>The scanner reads the structure of the Java tests before and after migration. It checks for lost assertions and newly disabled tests. A passing test run alone cannot establish that the original coverage survived.</p></details>
   <details><summary>What counts as a regression?</summary><p>Going from a compiling project to a broken build is a regression. Within the same phase, the engine compares compiler errors or failing tests. If a repair makes progress or holds steady, it resets the regression counter.</p></details>
  </section>
  <ModuleMap/>
  <section className="arch-block evidence-path">
   <div className="eyebrow">04 / Recorded examples</div>
   <h2>Two paths through the engine</h2>
   <p>These Hybrid runs show why the pipeline needs both an approval path and a stopping point.</p>
   <div className="examples">
    <article><h3>Spring PetClinic</h3><p>41/41 tests preserved → No repair attempts → Approved with medium-risk warnings</p><strong>Completed</strong></article>
    <article><h3>JDK 8 APIs</h3><p>48 compiler errors → Three repairs → 36 errors remaining</p><strong>Human review required</strong></article>
   </div>
   <details><summary>Which paths are available in the Workbench?</summary><p>Archived walkthroughs illustrate the stages using saved benchmark data. Live bundled projects support all three strategies. A public GitHub project requires an approved commit and runs OpenRewrite only in an offline worker. It can return a source ZIP, a file change manifest and a report. The web app never opens a pull request.</p></details>
  </section>
 </section>
}
