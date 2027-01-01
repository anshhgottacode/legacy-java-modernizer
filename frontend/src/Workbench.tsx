import {useState,useEffect,useRef} from 'react';
import {stages,type Mode} from './data';

export function timeline(mode:Mode){
 const descriptions=[
  'Scan source files and Maven dependencies for migration issues.',
  'Run the existing tests on Java 8 to establish a baseline.',
  mode==='openrewrite-only'?'Select deterministic recipes without model inference.':'Plan changes using the scan and project context.',
  mode==='llm-only'?'Skip OpenRewrite in AI-only mode.':'Apply OpenRewrite recipes to source files and build configuration.',
  mode==='openrewrite-only'?'Compile and run tests on Java 21 without AI retries.':'Test on Java 21 and use failures to guide bounded repairs.',
  'Check the test suite and review the scope of changes.',
  'Collect migration results in an HTML report.'
 ];
 return stages.map((s,i)=>({...s,name:i===4&&mode==='openrewrite-only'?'Verify':s.name,detail:descriptions[i],skip:i===3&&mode==='llm-only'}));
}

export function Pipeline({mode,index,finished,running,archive,stopped}:{mode:Mode;index:number;finished:boolean;running:boolean;stopped:boolean;archive:boolean}){
 return <div className="flow">{timeline(mode).map((s,i)=>{
  const current=i===index&&!finished;
  const done=!s.skip&&(finished||i<index);
  return <div className={'stage '+(s.skip?'skipped':done?'done':current?'current':'')} key={s.id}>
   <span className={'step-circle '+(current&&running?'pulsing':'')}>{s.skip?'–':done?'✓':'0'+(i+1)}</span>
   <details><summary><strong>{s.name}</strong><small>{s.skip?'Skipped':current?(running?(archive?'Simulating':'Running'):stopped?(archive?'Simulation stopped':'Last stage'):'Paused'):''}</small></summary><p>{s.detail}</p></details>
  </div>
 })}</div>
}

export function Elapsed({start,end}:{start:string;end:string|null}){
 const [now,tick]=useState(Date.now);
 useEffect(()=>{if(end)return;const id=setInterval(()=>tick(Date.now()),1000);return()=>clearInterval(id)},[end]);
 const seconds=Math.max(0,Math.floor(((end?Date.parse(end):now)-Date.parse(start))/1000));
 return <span>{Math.floor(seconds/60)}m {String(seconds%60).padStart(2,'0')}s</span>
}

export function Output({lines,archive,empty}:{lines:string[];archive:boolean;empty:string}){
 const [follow,setFollow]=useState(true);
 const [expanded,expand]=useState(false);
 const [hidden,hide]=useState<string[]>([]);
 const [message,notify]=useState('');
 const pane=useRef<HTMLPreElement>(null);
 // A live snapshot can drop older lines when the runner buffer fills.
 let overlap=Math.min(hidden.length,lines.length);
 while(overlap&&!hidden.slice(-overlap).every((v,i)=>lines[i]===v))overlap--;
 const visible=lines.slice(overlap);
 const content=visible.join('\n');
 useEffect(()=>{if(follow&&pane.current)pane.current.scrollTop=pane.current.scrollHeight},[content,follow,expanded]);
 useEffect(()=>{if(!message)return;const id=setTimeout(()=>notify(''),2000);return()=>clearTimeout(id)},[message]);
 async function copy(){try{await navigator.clipboard.writeText(content);notify('Copied')}catch{notify('Select text to copy')}}
 return <details className="runner-console" open onToggle={e=>{if(e.currentTarget.open&&follow&&pane.current)pane.current.scrollTop=pane.current.scrollHeight}}>
  <summary>{archive?'Simulated output':'Runner output'}</summary>
  <div className="tools">
   <button onClick={()=>setFollow(!follow)}>{follow?'Pause scroll':'Follow output'}</button>
   <button onClick={copy} disabled={!content}>{message||'Copy'}</button>
   <button onClick={()=>hide([...lines])} disabled={!content}>Clear</button>
   <button onClick={()=>expand(!expanded)}>{expanded?'Shrink':'Expand'}</button>
  </div>
  <pre ref={pane} tabIndex={0} className={expanded?'tall':''}>{visible.length?visible.map((line,i)=>
   <span key={i} className={/\b(ERROR|FAILED|FAIL)\b/i.test(line)?'bad':/\b(WARN|WARNING|TIMEOUT|NEEDS_HUMAN_REVIEW)\b/i.test(line)?'warn':/\b(SUCCESS|PASS|COMPLETED)\b/i.test(line)?'ok':''}>{line}{'\n'}</span>
  ):hidden.length?'Output cleared.':empty}</pre>
 </details>
}
