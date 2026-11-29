// Run: node design-system/generate.mjs
// File-backed OpenPencil CLI only; never connects to an editor session.
import { writeFileSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
const out = dirname(fileURLToPath(import.meta.url));
const cli = process.env.OPENPENCIL_CLI || '/tmp/nboard-openpencil/node_modules/.bin/openpencil';
const shell = (args, input) => { const p = spawnSync(cli, args, { input, encoding:'utf8', maxBuffer: 32*1024*1024 }); if (p.status) throw Error(`${args.join(' ')}\n${p.stdout}\n${p.stderr}`); return p.stdout; };
const primitives = {
  light: {keyboard:'#F3F3F3',key:'#FFFFFF',special:'#E2E2E2',text:'#171717',muted:'#666666',accent:'#C52228',accentText:'#FFFFFF',raised:'#FFFFFF',selection:'#A91D23'},
  dark: {keyboard:'#141414',key:'#242424',special:'#343434',text:'#F5F5F5',muted:'#B0B0B0',accent:'#C52228',accentText:'#FFFFFF',raised:'#242424',selection:'#A91D23'},
  amoled: {keyboard:'#000000',key:'#111111',special:'#242424',text:'#F5F5F5',muted:'#B0B0B0',accent:'#C52228',accentText:'#FFFFFF',raised:'#111111',selection:'#A91D23'}
};
const sizes = {target:48,key:48,icon:20,gap:4,gutter:16,keyRadius:10,radius:12,chipRadius:12,caption:12,body:14,title:18};
const aliases = {surface:'keyboard',control:'key',secondary:'special',ink:'text',quiet:'muted',brand:'accent',brandInk:'accentText',overlay:'raised',selected:'selection'};
const roles = {background:'surface',foreground:'ink',primary:'brand','primary-foreground':'brandInk',input:'control',ring:'brand',border:'secondary',muted:'secondary','muted-foreground':'quiet',card:'control','card-foreground':'ink',popover:'overlay','popover-foreground':'ink',accent:'brand','accent-foreground':'brandInk',destructive:'brand','destructive-foreground':'brandInk','key-background':'control','key-special':'secondary','key-text':'ink','space-text':'quiet','toolbar-background':'surface','tool-background':'control','selection-background':'selected','focus-ring':'brand','ink-canvas':'overlay','sticker-background':'control','action-strong':'ink','action-strong-foreground':'surface','action-highlight':'brand','action-highlight-foreground':'brandInk'};
const format = o => Object.entries(o).map(([k,v])=>`  ${k}: ${v};`).join('\n');
const tokens = `/* Nboard Nothing-inspired palette; Geist UI, DotGothic16 for short branding only. */\n@font-face { font-family: "Geist"; src: url("../app/src/main/res/font/geist_variable.ttf") format("truetype"); font-weight: 100 900; font-display: swap; }\n@font-face { font-family: "DotGothic16"; src: url("../app/src/main/res/font/dotgothic16_regular.ttf") format("truetype"); font-weight: 400; font-display: swap; }\n:root {\n${Object.entries(primitives).map(([mode,p])=>format(Object.fromEntries(Object.entries(p).map(([k,v])=>[`--ds-token-${mode}-${k}`,v])))).join('\n')}\n${format(Object.fromEntries(Object.entries(sizes).map(([k,v])=>[`--ds-token-${k}`,`${v}px`])))}\n  --ds-font-body: "Geist", sans-serif;\n  --ds-font-brand: "DotGothic16", "Geist", sans-serif;\n  --ds-token-motion-fast: 120ms;\n  --ds-token-motion-standard: 200ms;\n}\n`;
const aliasCss = `@import './tokens.css';\n:root {\n${Object.keys(primitives).map(mode=>format(Object.fromEntries(Object.entries(aliases).map(([k,v])=>[`--ds-alias-${mode}-${k}`,`var(--ds-token-${mode}-${v})`])))).join('\n')}\n${format(Object.keys(sizes).map(k=>[`--ds-alias-${k}`,`var(--ds-token-${k})`]).reduce((a,[k,v])=>(a[k]=v,a),{}))}\n  --ds-alias-motion-fast: var(--ds-token-motion-fast);\n  --ds-alias-motion-standard: var(--ds-token-motion-standard);\n}\n`;
const mapCss = `@import './aliases.css';\n${Object.keys(primitives).map(mode=>`${mode==='light'?':root, ':''}[data-theme="${mode}"] {\n${format(Object.fromEntries(Object.entries(roles).map(([k,v])=>[`--${k}`,`var(--ds-alias-${mode}-${mode==='light'&&['ring','focus-ring'].includes(k)?'ink':v})`])))}\n  --control-target: var(--ds-alias-target);\n  --key-height: var(--ds-alias-key);\n  --key-radius: var(--ds-alias-keyRadius);\n  --control-radius: var(--ds-alias-radius);\n  --layout-gutter: var(--ds-alias-gutter);\n}`).join('\n')}\n:root { --font-body: var(--ds-font-body); --font-brand: var(--ds-font-brand); --motion-fast: var(--ds-alias-motion-fast); --motion-standard: var(--ds-alias-motion-standard); }\n@media (prefers-reduced-motion: reduce) { :root { --motion-fast: 0ms; --motion-standard: 0ms; } }\n`;
writeFileSync(join(out,'tokens.css'),tokens); writeFileSync(join(out,'aliases.css'),aliasCss); writeFileSync(join(out,'map.css'),mapCss);
const scratch = mkdtempSync(join(tmpdir(),'nboard-design-'));
try {
  const seed = join(scratch,'seed.html'); writeFileSync(seed,'<!doctype html><html><body><div style="width:1px;height:1px"></div></body></html>');
  const fig = join(out,'design-system.fig'); shell(['import',seed,'-o',fig]);
  const author = `
const primitives=${JSON.stringify(primitives)}, sizes=${JSON.stringify(sizes)}, aliases=${JSON.stringify(aliases)}, roles=${JSON.stringify(roles)};
const rgb=h=>({r:parseInt(h.slice(1,3),16)/255,g:parseInt(h.slice(3,5),16)/255,b:parseInt(h.slice(5,7),16)/255});
const collection=n=>figma.variables.createVariableCollection(n);
const tokens=collection('Tokens'), alias=collection('Aliases'), map=collection('Map');
tokens.renameMode(tokens.modes[0].modeId,'Light'); tokens.addMode('Dark'); tokens.addMode('AMOLED');
alias.renameMode(alias.modes[0].modeId,'Light'); alias.addMode('Dark'); alias.addMode('AMOLED');
map.renameMode(map.modes[0].modeId,'Light'); map.addMode('Dark'); map.addMode('AMOLED');
const modes=['Light','Dark','AMOLED'], palettes=[primitives.light,primitives.dark,primitives.amoled];
function variable(coll,name,type,values){const v=figma.variables.createVariable(name,coll,type);coll.modes.forEach((m,i)=>{try{v.setValueForMode(m.modeId,values[i]);}catch(e){throw Error(name+' ['+m.name+'] '+e.message)}});return v;}
const tokenVars={};for(const k of Object.keys(primitives.light))tokenVars[k]=variable(tokens,'color/'+k,'COLOR',palettes.map(p=>rgb(p[k])));
for(const [k,n] of Object.entries(sizes))tokenVars['size/'+k]=variable(tokens,'size/'+k,'FLOAT',modes.map(()=>n));
const aliasVars={};for(const [k,source] of Object.entries(aliases))aliasVars[k]=variable(alias,'color/'+k,'COLOR',modes.map(()=>({type:'VARIABLE_ALIAS',id:tokenVars[source].id})));
for(const k of Object.keys(sizes))aliasVars[k]=variable(alias,'size/'+k,'FLOAT',modes.map(()=>({type:'VARIABLE_ALIAS',id:tokenVars['size/'+k].id})));
const mapped={};for(const [k,a] of Object.entries(roles))mapped[k]=variable(map,'role/'+k,'COLOR',modes.map((mode,i)=>({type:'VARIABLE_ALIAS',id:aliasVars[i===0&&['ring','focus-ring'].includes(k)?'ink':a].id})));
for(const k of ['target','key','gutter'])mapped[k]=variable(map,'size/'+k,'FLOAT',modes.map(()=>({type:'VARIABLE_ALIAS',id:aliasVars[k].id})));
await figma.loadFontAsync({family:'Geist',style:'Regular'});await figma.loadFontAsync({family:'DotGothic16',style:'Regular'});
function paint(node,role){const aliasName=roles[role], source=aliases[aliasName]||'key';node.fills=[figma.variables.setBoundVariableForPaint({type:'SOLID',color:rgb(primitives.light[source])},'color',mapped[role])];}
function frame(name,x,y,w,h,fill,rad=0,parent=figma.currentPage){const f=figma.createFrame();f.name=name;f.x=x;f.y=y;f.resize(w,h);f.cornerRadius=rad;if(fill)paint(f,fill);else f.fills=[];parent.appendChild(f);return f;}
function text(name,content,x,y,w,h,size=sizes.body,role='foreground',parent=figma.currentPage,bold=false,brand=false){const t=figma.createText();t.name=name;t.fontName={family:brand?'DotGothic16':'Geist',style:'Regular'};t.fontSize=size;t.characters=content;t.resize(w,h);t.x=x;t.y=y;paint(t,role);parent.appendChild(t);return t;}
function label(content,x,y,w=480,size=sizes.body,parent=figma.currentPage,role='foreground',bold=false,brand=false){return text(content,content,x,y,w,size*1.55,size,role,parent,bold,brand);}
function page(name){const p=figma.createPage();p.name=name;figma.currentPage=p;return p;}
function theme(board,index){for(const coll of [tokens,alias,map])board.setExplicitVariableModeForCollection(coll,coll.modes[index].modeId);}
const found=page('01 Foundations');frame('Canvas',0,0,1260,820,'background');
for(let col=0;col<3;col++){const mode=modes[col],p=palettes[col],x=36+col*410;const board=frame(mode+' palette',x,80,380,700,'background',sizes.radius);theme(board,col);label(mode+' / keyboard',16,18,350,24,board,'foreground',true);let y=72;for(const [n,a] of Object.entries({Keyboard:'background',Key:'key-background',Special:'key-special',Ink:'foreground',Accent:'primary',Space:'space-text',Pressed:'selection-background'})){frame(n,16,y,76,40,a,sizes.keyRadius,board);label(n+' · '+p[({background:'keyboard','key-background':'key','key-special':'special',foreground:'text',primary:'accent','space-text':'muted','selection-background':'selection'})[a]],104,y+9,260,15,board);y+=68;}label('48dp target · 10dp key · 12dp control',16,644,350,13,board);}
label('NBOARD',36,20,1000,30,found,'foreground',false,true);
const componentPage=page('02 Components');frame('Canvas',0,0,1260,5260,'background');label('NBOARD',36,20,1150,28,componentPage,'foreground',false,true);
const specs=[
['Button','Action',134,48,'primary',true],['Icon Button','+',48,48,'key-background',true],['Badge','NEW',76,32,'primary',true],['Avatar','AB',48,48,'key-special',false],['Toggle','ON',88,48,'key-special',true],
['Field','Field · helper / error',250,80,'key-background',true],['Input','Type here',240,48,'key-background',true],['Textarea','Write a message',250,96,'key-background',false],['Select','Language  ⌄',200,48,'key-background',true],['Checkbox','✓',48,48,'key-background',true],['Radio','●',48,48,'key-background',true],['Switch','●   ○',88,48,'key-special',true],
['Tabs','Keyboard   Tools',240,48,'key-background',true],['Breadcrumb','Settings  /  Input',220,48,'key-background',false],['Sidebar Item','Appearance',200,48,'key-background',true],['Card','Keyboard settings',260,110,'key-background',false],['Separator','',240,4,'border',false],
['Dialog','Save voice model?',300,146,'card',false],['Menu','Edit   Paste   Scan',260,120,'card',false],['Tooltip','Long press for options',220,48,'card',false],
['Table','Language   Layout    Default',320,110,'card',false],['Alert','Action needs permission',300,80,'key-special',true],['Toast','Saved on this device',250,64,'card',false],['Progress','Loading 40%',240,48,'key-special',false],['Skeleton','',220,48,'key-special',false],['Empty State','No stickers yet',260,110,'card',false],
['Keycap','a',56,56,'key-background',true],['ToolChip','Scan codes',124,48,'tool-background',true],['Prediction','bonjour',128,48,'key-background',true],['CredentialSuggestion','user@example.com',230,48,'key-background',false],['InkCanvas','Draw here',300,160,'ink-canvas',false],['StickerTile','+',90,90,'sticker-background',true]
];
const component={};let row=0,col=0;
for(const [name,copy,w,h,fill,variants] of specs) {
  const x=36+col*405,y=100+row*220;
  const state=['Toggle','Checkbox','Radio','Switch','Tabs','Sidebar Item','Icon Button'].includes(name)?'Selected':['Button','Badge','Keycap','ToolChip'].includes(name)?'Pressed':['Field','Input'].includes(name)?'Invalid':'Focused';
  const make=(s,xx,yy)=>{
    const shade=name==='Icon Button'&&s!=='Selected'?null:s==='Selected'?'primary':s==='Pressed'?'selection-background':fill;
    const c=frame(variants?'State='+s:name,xx,yy,w,h,shade,name==='Keycap'?sizes.keyRadius:name==='Icon Button'?24:sizes.radius);
    if(s==='Focused'||s==='Invalid') {
      c.strokes=[figma.variables.setBoundVariableForPaint({type:'SOLID',color:rgb(primitives.light.text)},'color',mapped['focus-ring'])];
      c.strokeWeight=2;
    }
    if(s==='Disabled')c.opacity=0.4;
    const ink=['primary','selection-background'].includes(shade)?'primary-foreground':'foreground';
    if(copy)label(s==='Loading'?'Loading…':copy,w<80?8:16,Math.max(10,(h-24)/2),w<80?w-12:w-28,w<80?18:sizes.body,c,ink,false);
    return figma.createComponentFromNode(c);
  };
  const normal=make('Default',x,y+30);
  if(variants) {
    const side=w<=180;
    const alternate=make(state,side?x+w+12:x,side?y+30:y+h+40);
    const others=[];
    if(name==='Button'||name==='Icon Button'||name==='ToolChip')others.push(make('Disabled',x,y+h+44));
    if(name==='Button')others.push(make('Loading',x+w+12,y+h+44));
    const set=figma.combineAsVariants([normal,alternate,...others],componentPage);
    set.name=name;set.x=x;set.y=y+30;
    if(name==='Icon Button')component['Icon Button selected']=alternate;
  } else {normal.name=name;normal.x=x;normal.y=y+30;}
  component[name]=normal;
  label(name,x,y-16,380,13,componentPage,'foreground',true);
  col++;if(col===3){col=0;row++;}
}
const gridMain=figma.createComponentFromNode(frame('Tool grid item',850,2580,104,72,'key-background',sizes.radius,componentPage));
text('Symbol','⌘',41,5,32,28,20,'foreground',gridMain);
text('Tool label','Tools',8,45,90,20,sizes.caption,'foreground',gridMain);
component['Tool grid item']=gridMain;
label('Tool grid item',850,2550,340,13,componentPage,'foreground',true);
// Feature variants are editable static specimens, not a claim of runtime behavior.
const features=[
  {name:'Inline Completion',states:['Preview','Accepted','Dismissed'],w:336,h:230,heading:'Complete “Good morn…”',description:['Preview • before insertion','Accepted • inserted in same editor','Dismissed • no edit'],chips:['Suggestion','Accept','Dismiss'],tiles:['Good','morning','→']},
  {name:'Language Model + CJK',states:['Not installed','Downloading','Ready'],w:336,h:230,heading:'Languages · Japanese model',description:['Download explicitly · 42 MB','Downloading · 42% · Cancel','Ready · local candidates'],chips:['Download','候補','変換'],tiles:['候補','変換','確定']},
  {name:'Translation Panel',states:['Ready','Translating','Error'],w:336,h:230,heading:'Translate · EN → FR',description:['Source: Good morning','Translating locally…','Unavailable · retry'],chips:['EN → FR','Bonjour','Insert'],tiles:['EN','→','FR']},
  {name:'GIF Search',states:['Loading','Results','Error'],w:336,h:230,heading:'GIFs · configured provider',description:['Searching · no results yet','Results · attribution visible','Provider unavailable · Retry'],chips:['Search GIFs','GIF tile','Credit'],tiles:['GIF 1','GIF 2','GIF 3']},
  {name:'Sticker Creator',states:['Source','Processing','Result'],w:336,h:230,heading:'Stickers · create',description:['Pick photo · emoji mix · generate','Removing background locally…','Preview · save or insert'],chips:['Photo','Emoji mix','Save'],tiles:['Photo','Avatar','Emoji']},
  {name:'Floating Controls',states:['Floating','Resizing','Docked'],w:336,h:230,heading:'Layout · floating keyboard',description:['Drag handle · resize · dock','Resize handles · minimum size','Docked · restore floating'],chips:['Drag','Resize','Dock'],tiles:['≡ drag','↗ resize','⇲ dock']},
  {name:'Encrypted WebDAV Sync',states:['Setup','Syncing','Conflict'],w:336,h:230,heading:'Sync dictionary',description:['Server URL · credentials on device','Syncing encrypted changes…','Conflict · keep local / remote'],chips:['Connect','Sync now','Resolve'],tiles:['https://','Local','Remote']},
  {name:'Verification Picker',states:['Empty','Candidates','Inserted'],w:336,h:230,heading:'Codes · paste verification',description:['Explicit paste or provider autofill','Select detected code • 482 931','Inserted in same editor session'],chips:['Paste','482 931','Dismiss'],tiles:['482 931','Paste','Select']}
];
const featureComponents={};
features.forEach((spec,index)=>{
  const x=36+(index%3)*405,y=2690+Math.floor(index/3)*760;
  label(spec.name,x,y-20,380,13,componentPage,'foreground',true);
  const mains=spec.states.map((state,position)=>{
    const c=frame('State='+state,x,y+position*(spec.h+10),spec.w,spec.h,'card',sizes.radius);
    c.strokes=[figma.variables.setBoundVariableForPaint({type:'SOLID',color:rgb(primitives.light.special)},'color',mapped['border'])];
    c.strokeWeight=1;
    text('Title',spec.heading,16,12,spec.w-32,28,sizes.title,'foreground',c,true);
    text('State label',state.toUpperCase(),16,43,spec.w-32,20,sizes.caption,'muted-foreground',c,true);
    text('Status',spec.description[position],16,68,spec.w-32,36,sizes.body,'foreground',c);
    // Editable content silhouettes: candidate strip, provider GIF grid, sticker
    // sources, drag handles, and sync conflict choices share neutral mapped roles.
    spec.tiles.forEach((caption,k)=>{
      const tile=frame('Content tile '+(k+1),16+k*104,108,96,48,
        spec.name==='GIF Search'&&state==='Results'?'action-highlight':'key-background',8,c);
      text('Content label',caption,8,13,84,22,sizes.caption,
        spec.name==='GIF Search'&&state==='Results'?'action-highlight-foreground':'foreground',tile,true);
    });
    // Three 48dp editable action regions, with independent role-bound fills and text.
    let left=16;
    spec.chips.forEach((copy,k)=>{
      const width=k===0?120:k===1?96:spec.w-48-216;
      const strong=k===1 && position!==0;
      const control=frame('Action '+(k+1),left,spec.h-60,width,48,strong?'action-strong':k===0?'action-highlight':'key-background',sizes.radius,c);
      text('Action label',copy,8,13,width-16,22,sizes.caption,strong?'action-strong-foreground':k===0?'action-highlight-foreground':'foreground',control,true);
      left+=width+8;
    });
    if(state==='Error'||state==='Conflict') {
      c.strokes=[figma.variables.setBoundVariableForPaint({type:'SOLID',color:rgb(primitives.light.text)},'color',mapped['focus-ring'])];
      c.strokeWeight=2;
    }
    return figma.createComponentFromNode(c);
  });
  const set=figma.combineAsVariants(mains,componentPage);set.name=spec.name;set.x=x;set.y=y;
  featureComponents[spec.name]=mains;
});
const patterns=page('03 Patterns');frame('Canvas',0,0,1220,1110,'background');label('NBOARD',30,18,1150,28,patterns,'foreground',false,true);
function instance(name,parent,x,y,w){const c=component[name];const i=c.createInstance();parent.appendChild(i);i.x=x;i.y=y;if(w&&Math.abs(w-i.width)>1)i.resize(w,i.height);return i;}
const gridTools=[['Edit','/'],['Handwrite','~'],['Scan','▧'],['Stickers','◉'],['Create sticker','+'],['GIFs','▣'],['Translate','⇄'],['Languages','文'],['Codes','#'],['Size & position','↔'],['Layout','▦'],['Sync dictionary','↻'],['Dictate','◌'],['Voice model','◉'],['Settings','*']];
function keyboard(title,x,y,w,mode,pending) {
  const gutter=sizes.gutter,board=frame(title,x,y,w,650,'background',sizes.radius);
  theme(board,modes.indexOf(mode));
  label(title,gutter,10,w-2*gutter,16,board,'foreground',true);
  const icons=[['Tools','▦'],['Edit','/'],['Translate','⇄'],['Dictate','◌']];
  icons.forEach(([name,glyph],k)=>{
    const button=instance(k===0?'Icon Button selected':'Icon Button',board,gutter+k*(w-2*gutter-48)/3,40);
    button.name=name+' icon · 48dp';
    const t=button.findOne(n=>n.type==='TEXT');if(t)t.characters=glyph;
  });
  const header=frame('Pinned menu header',gutter,98,w-2*gutter,48,'background',0,board);
  label('Tools',0,12,150,18,header,'foreground',true);
  const close=instance('ToolChip',header,header.width-72,0,72);
  close.name='Close menu';
  const closeText=close.findOne(n=>n.type==='TEXT');if(closeText)closeText.characters='Close';
  if(pending) {
    const confirm=instance('ToolChip',board,gutter,156,w-2*gutter);
    confirm.name='Insert scanned text · pending confirmation';
    const t=confirm.findOne(n=>n.type==='TEXT');if(t)t.characters='';
    text('Insert scanned text label','Insert scanned text',gutter+16,169,w-2*gutter-32,24,sizes.body,'foreground',board);
  }
  const top=pending?218:156;
  const viewport=frame('Scrollable tools viewport',gutter,top,w-2*gutter,400,null,0,board);
  viewport.clipsContent=true;
  const cellWidth=(viewport.width-16)/3;
  gridTools.forEach(([name,glyph],k)=>{
    const item=instance('Tool grid item',viewport,(k%3)*(cellWidth+8),Math.floor(k/3)*80,cellWidth);
    item.name=name+' tool';
    const symbol=item.findOne(n=>n.name==='Symbol'),caption=item.findOne(n=>n.name==='Tool label');
    if(symbol)symbol.characters=glyph;
    if(caption)caption.characters=name;
  });
  return board;
}
keyboard('Narrow / Pending scan · Light 360dp',30,90,360,'Light',true);
keyboard('Wide / Dark · 760dp',420,90,760,'Dark',false);
const oled=frame('AMOLED / tools + stickers',30,790,560,260,'background',sizes.radius);theme(oled,2);label('AMOLED · Sticker panel',16,16,510,20,oled,'foreground',true);instance('Tool grid item',oled,16,60);instance('StickerTile',oled,16,140);instance('Empty State',oled,122,140);
const settings=frame('Settings + form',620,790,560,260,'background',sizes.radius);label('Keyboard settings',16,16,500,22,settings,'foreground',true);instance('Tabs',settings,16,58);instance('Field',settings,16,114);instance('Switch',settings,300,114);
const featurePage=page('04 Feature Modules');frame('Canvas',0,0,1260,2820,'background');
label('NBOARD / Feature modules · editable state specimens',30,16,1200,28,featurePage,'foreground',true);
const featureModes=['Light','Dark','AMOLED'];
featureModes.forEach((mode,i)=>{
  const x=30+i*410;
  const column=frame(mode+' / narrow 360dp',x,60,360,2710,'background',16);
  theme(column,i);
  label(mode+' · 360dp specimens',12,10,356,18,column,'foreground',true);
  features.forEach((spec,j)=>{
    const y=48+j*330;
    label(spec.name,12,y,350,14,column,'foreground',true);
    const variant=featureComponents[spec.name][(j+i)%spec.states.length];
    const instance=variant.createInstance();column.appendChild(instance);instance.x=12;instance.y=y+30;
    label('State: '+spec.states[(j+i)%spec.states.length],12,y+spec.h+36,352,12,column,'foreground');
  });
});
figma.root.children.find(p=>p.name==='DOM/CSS')?.remove();
return {pages:figma.root.children.map(p=>p.name),families:specs.length+features.length+1,sets:componentPage.findAll(n=>n.type==='COMPONENT_SET').length,instances:patterns.findAll(n=>n.type==='INSTANCE').length+featurePage.findAll(n=>n.type==='INSTANCE').length,variables:figma.variables.getLocalVariables().length};
`;
  const info = shell(['eval',fig,'--write','--json','--stdin'],author); console.log(info);
  for(const [pageName,filename] of [['01 Foundations','foundations.png'],['02 Components','components.png'],['03 Patterns','patterns.png'],['04 Feature Modules','feature-modules.png']]) shell(['export',fig,'--page',pageName,'-f','png','-s','1','-o',join(out,filename)]);
  console.log('Saved editable library and four board renders.');
} finally {rmSync(scratch,{recursive:true,force:true});}
