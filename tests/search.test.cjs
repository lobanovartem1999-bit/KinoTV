const assert=require('node:assert/strict');
for(const liftFirst of [true,false]){
 const {env,run}=require('./launcher.cjs')();
 const a={name:'Ёлки',url:'https://mg.lordfilm.md/1',info:'2010'};
 env.result({entries:[a]},run('task.id'));
 env.search('елки',true);
 const job=run('combined');
 const lift=()=>env.liftResult(job.lift,{entries:[{...a,url:'https://liftapp.ink/info/1'}]});
 const lord=()=>env.result({entries:[a,{...a,name:'Чужой'}]},job.lord);
 (liftFirst?lift:lord)();
 assert.equal(run('screen'),'catalog');assert.equal(run('catalog.entries.length'),1);
 (liftFirst?lord:lift)();
 assert.equal(run('catalog.entries.length'),1);
 assert.equal(run('catalog.entries[0].alternatives[0].provider'),'Lift');
 env.back();
 assert.ok(run('catalog.dashboard'));
}
