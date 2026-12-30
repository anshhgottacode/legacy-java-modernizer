export type Mode = 'hybrid' | 'openrewrite-only' | 'llm-only';
export const modes: {id:Mode;name:string;description:string}[] = [
  {id:'hybrid',name:'Hybrid',description:'OpenRewrite + targeted AI repair'},
  {id:'openrewrite-only',name:'OpenRewrite',description:'Deterministic recipes only'},
  {id:'llm-only',name:'AI only',description:'Model-led transformations'},
];
export const repos = [
  {id:'spring-petclinic',name:'Spring PetClinic',type:'Reference application',description:'A full Spring MVC application with persistence and controller tests.',tests:41},
  {id:'legacy-employee-crud',name:'Employee CRUD',type:'Spring Security / CRUD',description:'Employee management and security configuration.',tests:5},
  {id:'legacy-security-portal',name:'Security Portal',type:'Authorization',description:'Method security and authorization migration.',tests:7},
  {id:'legacy-jdk8-apis',name:'JDK 8 APIs',type:'Removed Java APIs',description:'Legacy APIs that require semantic replacements.',tests:5},
];
export type Result = {repo:string;mode:Mode;status:string;tests:string;time:string;tokens:number|null;calls:number|null;retries:number|null;note:string};
export const results:Result[] = [
 {repo:'spring-petclinic',mode:'hybrid',status:'COMPLETED',tests:'41/41',time:'13:05',tokens:4292,calls:2,retries:0,note:'Approved with medium-risk scope warnings; preserved baseline tests.'},
 {repo:'spring-petclinic',mode:'openrewrite-only',status:'COMPLETED',tests:'41/41',time:'14:34',tokens:0,calls:0,retries:0,note:'Mechanical migration completed without AI.'},
 {repo:'spring-petclinic',mode:'llm-only',status:'TIMEOUT',tests:'—',time:'30:50+',tokens:null,calls:null,retries:0,note:'Timed out while rewriting the large Maven POM.'},
 {repo:'legacy-employee-crud',mode:'hybrid',status:'NEEDS_HUMAN_REVIEW',tests:'Compile fail',time:'06:08',tokens:9738,calls:4,retries:3,note:'Bounded repair reduced failures; one compiler error remained.'},
 {repo:'legacy-employee-crud',mode:'openrewrite-only',status:'NEEDS_HUMAN_REVIEW',tests:'0/5',time:'07:17',tokens:0,calls:0,retries:0,note:'Compiled, but runtime security configuration broke the tests.'},
 {repo:'legacy-employee-crud',mode:'llm-only',status:'NEEDS_HUMAN_REVIEW',tests:'Compile fail',time:'06:13',tokens:12989,calls:8,retries:3,note:'Two compiler errors remained after repair.'},
 {repo:'legacy-security-portal',mode:'hybrid',status:'ERROR',tests:'0/7 → abort',time:'03:10',tokens:null,calls:null,retries:1,note:'Historical run aborted on blank AI patch; the engine was hardened afterward.'},
 {repo:'legacy-security-portal',mode:'openrewrite-only',status:'NEEDS_HUMAN_REVIEW',tests:'0/7',time:'03:45',tokens:0,calls:0,retries:0,note:'Runtime authorization configuration failed.'},
 {repo:'legacy-security-portal',mode:'llm-only',status:'NEEDS_HUMAN_REVIEW',tests:'Compile fail',time:'05:38',tokens:15078,calls:9,retries:3,note:'Six compiler errors remained.'},
 {repo:'legacy-jdk8-apis',mode:'hybrid',status:'NEEDS_HUMAN_REVIEW',tests:'Compile fail',time:'05:53',tokens:13305,calls:4,retries:3,note:'Compiler errors reduced from 48 to 36.'},
 {repo:'legacy-jdk8-apis',mode:'openrewrite-only',status:'NEEDS_HUMAN_REVIEW',tests:'Compile fail',time:'03:04',tokens:0,calls:0,retries:0,note:'48 compiler errors remained.'},
 {repo:'legacy-jdk8-apis',mode:'llm-only',status:'NEEDS_HUMAN_REVIEW',tests:'Compile fail',time:'05:03',tokens:17213,calls:11,retries:3,note:'36 compiler errors remained.'},
];
export const stages = [
 {id:'SCAN',name:'Scan',detail:'JavaParser identifies deprecated APIs, framework patterns, and test baselines.'},
 {id:'BASELINE_TEST',name:'Baseline',detail:'Docker runs the existing Maven test suite with Java 8.'},
 {id:'PLAN',name:'Plan',detail:'The planner chooses deterministic recipes and targeted semantic changes.'},
 {id:'DETERMINISTIC_REFACTOR',name:'Refactor',detail:'OpenRewrite transforms eligible sources and build configuration.'},
 {id:'TEST_LOOP',name:'Verify & repair',detail:'Java 21 tests guide bounded AI repair and regression rollback.'},
 {id:'REVIEW',name:'Review',detail:'AST integrity, scope checks and semantic review guard the migration.'},
 {id:'PR',name:'Report',detail:'The engine produces a report; this web demo never pushes a PR.'},
];
