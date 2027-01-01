const assert=require('node:assert/strict');
const calls=[];
const {env,run,timers}=require('./launcher.cjs')({
 prime:()=>calls.push('prime'),unprime:()=>calls.push('cancel')
});
const a={url:'https://mg.lordfilm.md/1',name:'A'};
env.result({entries:[a]},run('task.id'));
const n=env.document.activeElement={slotIndex:0};
env.preparePoster(a,n);
timers.at(-1).fn();
env.back();
env.leaveGrid();
assert.deepEqual(calls,['prime','cancel']);
run('light=true');
const count=timers.length;
env.preparePoster(a,n);
assert.equal(timers.length,count);
