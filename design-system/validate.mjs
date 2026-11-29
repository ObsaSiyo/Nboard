// Run: node design-system/validate.mjs after generate.mjs.
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { spawnSync } from 'node:child_process';
const dir=dirname(fileURLToPath(import.meta.url));
const cli=process.env.OPENPENCIL_CLI||'/tmp/nboard-openpencil/node_modules/.bin/openpencil';
const require=createRequire(join(dirname(cli),'../package.json'));
const css=require('css-tree');
const assert=(ok,message)=>{if(!ok)throw Error(message)};
const files=['tokens.css','aliases.css','map.css'];
const sheets={};for(const file of files){const source=readFileSync(join(dir,file),'utf8');let failures=[];sheets[file]=css.parse(source,{onParseError:e=>failures.push(e.message)});assert(!failures.length,`${file} CSS parsing: ${failures.join('; ')}`);}
assert(readFileSync(join(dir,'aliases.css'),'utf8').includes("@import './tokens.css'"),'aliases import');
function declarations(file,mode){const result={};css.walk(sheets[file],{visit:'Rule',enter(node){const selector=css.generate(node.prelude);if(file==='map.css'&&!selector.includes(`data-theme="${mode}"`)&&!selector.includes(':root {')&&!(mode==='light'&&selector===':root'))return;for(const child of node.block.children){if(child.type==='Declaration')result[child.property]=css.generate(child.value).trim();}}});return result;}
const ratios={};for(const mode of ['light','dark','amoled']){const all=Object.assign({},...files.map(f=>declarations(f,mode)));const resolving=new Set();function resolve(name){const raw=all[name];assert(raw!==undefined,`${mode}: missing ${name}`);assert(!resolving.has(name),`${mode}: circular ${name}`);resolving.add(name);const value=raw.replace(/var\((--[\w-]+)\)/g,(_,ref)=>resolve(ref));resolving.delete(name);assert(!value.includes('var('),`${mode}: unresolved ${name}`);return value;}
for(const name of Object.keys(all))resolve(name);
const lum=hex=>{assert(/^#[0-9a-fA-F]{6}$/.test(hex),`${mode}: not a color ${hex}`);const channels=[1,3,5].map(i=>parseInt(hex.slice(i,i+2),16)/255).map(x=>x<=0.04045?x/12.92:((x+0.055)/1.055)**2.4);return 0.2126*channels[0]+0.7152*channels[1]+0.0722*channels[2];};const contrast=(a,b)=>{const [hi,lo]=[lum(resolve(a)),lum(resolve(b))].sort((a,b)=>b-a);return (hi+0.05)/(lo+0.05)};
ratios[mode]={text:contrast('--foreground','--background'),key:contrast('--key-text','--key-background'),space:contrast('--space-text','--key-background'),accent:contrast('--primary-foreground','--primary'),pressed:contrast('--primary-foreground','--selection-background'),strong:contrast('--action-strong-foreground','--action-strong'),highlight:contrast('--action-highlight-foreground','--action-highlight'),focus:contrast('--focus-ring','--background')};for(const k of ['text','key','space','accent','pressed','strong','highlight'])assert(ratios[mode][k]>=4.5,`${mode} ${k} contrast ${ratios[mode][k].toFixed(2)}`);assert(ratios[mode].focus>=3,`${mode} focus contrast ${ratios[mode].focus.toFixed(2)}`);
}
const code=`
const components=figma.root.children.find(p=>p.name==='02 Components'),patterns=figma.root.children.find(p=>p.name==='03 Patterns'),features=figma.root.children.find(p=>p.name==='04 Feature Modules');
const sets=components.findAll(n=>n.type==='COMPONENT_SET'),mains=components.findAll(n=>n.type==='COMPONENT'),instances=[...patterns.findAll(n=>n.type==='INSTANCE'),...features.findAll(n=>n.type==='INSTANCE')];
const vars=figma.variables.getLocalVariables();
const fillRole=n=>vars.find(v=>v.id===(n.fills?.[0]?.boundVariables?.color?.id??n.boundVariables?.fills?.[0]?.id))?.name;
const boards=patterns.findAll(n=>n.type==='FRAME'&&n.name.startsWith('Narrow / Pending scan')||n.type==='FRAME'&&n.name.startsWith('Wide / Dark'));
const tools=['Edit','Handwrite','Scan','Stickers','Create sticker','GIFs','Translate','Languages','Codes','Size & position','Layout','Sync dictionary','Dictate','Voice model','Settings'];
const patternsChecked=boards.map(b=>({board:b.name,width:b.width,toolbar:b.findAll(n=>n.type==='INSTANCE'&&n.name.endsWith(' icon · 48dp')).map(n=>({name:n.name,x:n.x,width:n.width,height:n.height,role:fillRole(n.mainComponent)})),grid:b.findAll(n=>n.type==='INSTANCE'&&tools.some(t=>n.name===t+' tool')).map(n=>({name:n.name,x:n.x,y:n.y,width:n.width,height:n.height})),confirm:b.findAll(n=>n.name==='Insert scanned text · pending confirmation').map(n=>({width:n.width,role:fillRole(n.mainComponent)})),scanLabel:b.findOne(n=>n.name==='Insert scanned text label')?.characters,header:b.findAll(n=>n.name==='Pinned menu header').map(n=>({y:n.y,close:n.findAll(c=>c.name==='Close menu').length})),viewport:b.findAll(n=>n.name==='Scrollable tools viewport').map(n=>({y:n.y,clips:n.clipsContent})),keys:b.findAll(n=>n.type==='INSTANCE'&&n.mainComponent?.parent?.name==='Keycap').length}));
const typography=[...figma.root.children.flatMap(p=>p.findAll(n=>n.type==='TEXT'))].reduce((a,n)=>(a[n.fontName?.family]=(a[n.fontName?.family]??0)+1,a),{});
const primaryLabelsUseInk=mains.filter(n=>['role/primary','role/selection-background'].includes(fillRole(n)))
  .every(n=>n.findAll(c=>c.type==='TEXT').every(t=>fillRole(t)==='role/primary-foreground'));
const names=['Inline Completion','Language Model + CJK','Translation Panel','GIF Search','Sticker Creator','Floating Controls','Encrypted WebDAV Sync','Verification Picker'];
const featureSets=sets.filter(s=>names.includes(s.name));
const featureMains=featureSets.flatMap(s=>s.children.filter(c=>c.type==='COMPONENT'));
const featureInstances=features.findAll(n=>n.type==='INSTANCE');
const controls=featureMains.flatMap(m=>m.findAll(n=>n.name.startsWith('Action ')&&n.type==='FRAME'));
return {pages:figma.root.children.map(p=>p.name),sets:sets.length,mains:mains.length,families:sets.length+mains.filter(n=>n.parent?.type!=='COMPONENT_SET').length,
instances:instances.length,linked:instances.filter(n=>n.mainComponent?.type==='COMPONENT').length,
collections:figma.variables.getLocalVariableCollections().map(c=>({name:c.name,modes:c.modes.map(m=>m.name)})),
variables:vars.length,aliasValues:vars.filter(v=>Object.values(v.valuesByMode).some(x=>x?.type==='VARIABLE_ALIAS')).length,
bindings:mains.filter(c=>c.fills.some(p=>p.boundVariables?.color?.type==='VARIABLE_ALIAS')).length,primaryLabelsUseInk,
featureSets:featureSets.map(s=>({name:s.name,states:s.children.filter(c=>c.type==='COMPONENT').map(c=>c.name)})),
featureMains:featureMains.length,featureInstances:featureInstances.length,
featureControls:controls.length,controlMinimum:Math.min(...controls.map(c=>Math.min(c.width,c.height))),
featureBindings:controls.filter(c=>c.fills.some(p=>p.boundVariables?.color?.type==='VARIABLE_ALIAS')).length,
featureTextBindings:featureMains.every(c=>c.findAll(n=>n.type==='TEXT').every(t=>t.boundVariables?.fills?.[0]?.type==='VARIABLE_ALIAS')),
patternsChecked,typography,variantExamples:sets.slice(0,3).map(s=>({name:s.name,options:s.children.map(c=>c.name)}))};`;
const proc=spawnSync(cli,['eval',join(dir,'design-system.fig'),'--json','--code',code],{encoding:'utf8'});assert(!proc.status,proc.stderr||proc.stdout);const native=JSON.parse(proc.stdout);
assert(native.pages.includes('01 Foundations')&&native.pages.includes('02 Components')&&native.pages.includes('03 Patterns')&&native.pages.includes('04 Feature Modules'),'page readback');
assert(native.families===41&&native.sets===25&&native.instances>=70&&native.linked===native.instances,'component/variant/instance linkage');
assert(native.featureSets.length===8&&native.featureSets.every(s=>s.states.length===3&&s.states.every(n=>n.startsWith('State=')))&&native.featureMains===24&&native.featureInstances===24,'feature sets and theme specimens');
assert(native.featureControls===72&&native.controlMinimum>=48&&native.featureBindings===72&&native.featureTextBindings,'48dp feature actions and role bindings');
assert(native.collections.length===3&&native.collections.every(c=>c.modes.join()==='Light,Dark,AMOLED'),'native modes');
assert(native.variables>=74&&native.aliasValues>=50&&native.bindings>=60,'native variables, aliases, or bindings');
assert(native.patternsChecked.length===2&&native.patternsChecked.every(b=>{
  const cellWidth=(b.width-32-16)/3;
  return b.toolbar.map(x=>x.name).join()==='Tools icon · 48dp,Edit icon · 48dp,Translate icon · 48dp,Dictate icon · 48dp'
    &&b.toolbar.every((x,i)=>x.width===48&&x.height===48&&Math.abs(x.x-(16+i*(b.width-80)/3))<0.1&&x.role===(i===0?'role/primary':undefined))
    &&b.header.length===1&&b.header[0].close===1&&b.header[0].y===98&&b.viewport.length===1&&b.viewport[0].clips&&b.viewport[0].y>b.header[0].y
    &&b.grid.length===15&&b.grid.every((x,i)=>x.name===['Edit','Handwrite','Scan','Stickers','Create sticker','GIFs','Translate','Languages','Codes','Size & position','Layout','Sync dictionary','Dictate','Voice model','Settings'][i]+' tool'&&x.width>=48&&x.height>=48&&Math.abs(x.width-cellWidth)<0.1&&Math.abs(x.x-(i%3)*(cellWidth+8))<0.1&&x.y===Math.floor(i/3)*80)
    &&b.keys===0;
})&&native.patternsChecked[0].confirm.length===1&&native.patternsChecked[0].confirm[0].width===328&&native.patternsChecked[0].confirm[0].role==='role/tool-background'&&native.patternsChecked[0].scanLabel==='Insert scanned text'&&native.patternsChecked[1].confirm.length===0,'toolbar, pinned header, 15-tool grid replacing keys, and neutral scan confirmation');
assert(!native.typography.Inter&&native.typography.Geist>0&&native.typography.DotGothic16>0,'Geist UI and short dot-matrix branding');
for(const name of ['foundations.png','components.png','patterns.png','feature-modules.png'])assert(existsSync(join(dir,name))&&readFileSync(join(dir,name)).length>1000,`rendered ${name}`);
assert(native.primaryLabelsUseInk,'native primary and pressed labels must use contrasting ink in every theme');
console.log(JSON.stringify({css:'parsed and fully resolved in Light/Dark/AMOLED',ratios,native,previews:['foundations.png','components.png','patterns.png','feature-modules.png']},null,2));
