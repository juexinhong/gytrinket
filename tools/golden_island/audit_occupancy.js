'use strict';

// node src/tools/golden_island/audit_occupancy.js [--routes]
// Replay the cache writer's layout entirely in memory. Each packed cell stores
// its final writer as well as its block, including overwritten air.
const assert=require('node:assert/strict');
const frontage=require('./frontage');
const side=576, half=side/2, area=side*side, layers=384;
const column=(x,z)=>(z+half)*side+x+half;
const index=(x,y,z)=>(y+64)*area+column(x,z);
const xyz=i=>[i%side-half,Math.floor(i/area)-64,Math.floor(i/side)%side-half];
const planes=[], heights=new Int16Array(area).fill(191);
const palette=['air'], ids=new Map([['air',0]]), stages=['none'];
const cell=(x,y,z)=>planes[y+64]?.[column(x,z)]??0;
const ground=(x,z)=>heights[column(x,z)];
const get=(x,y,z)=>palette[cell(x,y,z)&4095];
const writer=(x,y,z)=>stages[cell(x,y,z)>>>12];
// Distinguish later cloud growth from changes made by another builder.
// Both reduce clearance, but need different fixes.
const solid=id=>!/^(air$|light\[|vine\[|.*_carpet$|gytrinket:cloud_)/.test(id);
const occupied=(x,y,z)=>y<=ground(x,z)||solid(get(x,y,z));
const owners=new Map(), snapshots=new Map(), districts=[], failures=[];
let stage, currentDistrict;
function set(x,y,z,id) {
    if (!ids.has(id)) ids.set(id,palette.push(id)-1);
    const data=planes[y+64]??=new Uint16Array(area);
    data[column(x,z)]=(stage<<12)|ids.get(id);
    if(currentDistrict) {
        const key=index(x,y,z);
        if(solid(id)) currentDistrict.shell.set(key,id);
        else currentDistrict.shell.delete(key);
    }
}
function room(r) {
    owners.set(r,stages[stage]);
    // Gables register after their own fieldstone and apertures are complete.
    // Snapshot the real roof (including deliberate holes) before later stairs.
    if (r.type!=='gable') return;
    const before=new Map();
    for(let x=r.x-r.rx;x<=r.x+r.rx;x++) for(let z=r.z-r.rz;z<=r.z+r.rz;z++)
        for(let y=r.base+1;y<=r.top;y++) before.set(index(x,y,z),get(x,y,z));
    snapshots.set(r,before);
}
function district(bounds) {
    currentDistrict={...bounds,shell:new Map()};
    districts.push(currentDistrict);
}
const api={set,get,ground,terrain:(x,z,y)=>{ heights[column(x,z)]=y; },room,district};
const {lots,skyline,rooms}=require('./layout')(api,name=>{
    currentDistrict=null;
    stage=stages.push(name)-1;
});
assert(stages.length<=16 && palette.length<=4096);
const houses=[...lots,...require('./fragments').houses];

function report(type,where,details) {
    failures.push(type+' at '+where.join(',')+' — '+details);
}
// Only face-connected changes count as one obstruction. Ignore scattered
// caps, trim, hanging lamps and isolated joints with an adjacent landing.
function largest(points) {
    const rest=new Set(points);
    let largest=[];
    for (const start of rest) {
        const queue=[start];
        rest.delete(start);
        for (const i of queue) for (const d of [1,-1,side,-side,area,-area])
            if (rest.delete(i+d)) queue.push(i+d);
        if(queue.length>largest.length) largest=queue;
    }
    return largest;
}
function checkLot(lot) {
    const {x,y,z,w,d,floors}=lot;
    const [dx,dz]={north:[0,-1],east:[1,0],south:[0,1],west:[-1,0]}[lot.front];
    const doorX=x+(w-1)*(1+dx)/2,doorZ=z+(d-1)*(1+dz)/2;
    // Require two blocks of width from the street through the threshold.
    // The path test alone follows only the centre of each doorway.
    for(let t=-1;t<=1;t++) {
        const a=doorX+t*dx,b=doorZ+t*dz;
        const clear=[-1,0,1].filter(k=>[1,2].every(h=>!occupied(a+k*dz,y+h,b+k*dx)));
        if(clear.length<2 || !clear.includes(0)) {
            report('Narrow doorway',[a,y+1,b],'no adjacent pair of clear lanes at house '+[x,y,z]);
            break;
        }
    }
    const sample=new Map();
    const pristine=(a,h,b)=>sample.get(index(a,h,b))??'air';
    require('./town')({set:(a,h,b,id)=>sample.set(index(a,h,b),id),get:pristine},[lot]);
    const added=[], removed=[], lostWindows=[];
    for(let a=x;a<x+w;a++) for(let b=z;b<z+d;b++) {
        const edge=Math.min(a-x,x+w-1-a,b-z,z+d-1-b);
        for(let h=y+1;h<=y+6*floors;h++) {
            const before=pristine(a,h,b), key=index(a,h,b);
            if(!solid(before)) {
                if(edge>=2 && occupied(a,h,b)) added.push(key);
            } else if(!occupied(a,h,b)) removed.push(key);
            if(before.includes('glass') && !get(a,h,b).includes('glass')) {
                // A projecting sash on a suspended house moves the old pane
                // one block outward. Count only glazing actually lost.
                const moved=[[a+1,b],[a-1,b],[a,b+1],[a,b-1]].some(([u,v])=>
                    !pristine(u,h,v).includes('glass') && get(u,h,v).includes('glass'));
                if(!moved) lostWindows.push(key);
            }
        }
    }
    const stripped=[];
    for(const [key,id] of sample) {
        const [a,h,b]=xyz(key);
        if(h>y+6*floors && solid(id) && !occupied(a,h,b)) stripped.push(key);
    }
    const inside=largest(added), hole=largest(removed), roof=largest(stripped);
    if(roof.length>=12) report('Stripped roof',xyz(roof[0]),roof.length+' connected missing roof blocks in house '+[x,y,z]);
    if(inside.length>=12) report('Room intrusion',xyz(inside[0]),inside.length+' connected blocks in house '+[x,y,z]);
    if(hole.length>=12) report('Cut house',xyz(hole[0]),hole.length+' connected missing blocks in house '+[x,y,z]);
    if(lostWindows.length>=6) report('Lost glazing',xyz(lostWindows[0]),lostWindows.length+' missing panes in house '+[x,y,z]);
}
function checkGable(r) {
    const {x,z,rx,rz,base,eaves}=r, roof=[], tiles=[], missing=[];
    const north=z-rz, south=z+rz, centre=Math.ceil(z);
    for (const [key,id] of snapshots.get(r)) {
        const [a,h,b]=xyz(key), now=get(a,h,b);
        if (id===now) continue;
        if (!solid(now) && solid(id)) {
            if(h>eaves) roof.push(key);
            else if(Math.abs(a-x)===rx-1 || b===north+1 || b===south-1) missing.push(key);
        }
        if(Math.abs(a-x)<=rx-2 && b>=north+2 && b<=south-2 &&
            h<=eaves && now.includes('deepslate') && !id.includes('deepslate')) tiles.push(key);
    }
    const lost=largest(roof), intrusion=largest(tiles);
    if(lost.length>=8 && missing.length>=8)
        report('Cut gable',xyz(lost[0]),roof.length+' roof and '+missing.length+' wall blocks removed');
    if(intrusion.length>=8) report('Roof inside gable',xyz(intrusion[0]),tiles.length+' foreign tiles below eaves');
    // Two three-block entrances, one on the west, one in the south gable.
    const clear=(a,b)=>![1,2].some(h=>occupied(a,base+h,b));
    for (const [a,b,dx,dz] of [[x-rx+1,centre,0,1],[x,south-1,1,0]]) {
        if(![-1,0,1].some(k=>clear(a+k*dx,b+k*dz)))
            report('Sealed gable door',[a,base+1,b],'all three openings blocked');
    }
}
function checkRoom(r) {
    const {type,x,z,rx,rz,base,top,eaves=top}=r;
    const owner=owners.get(r);
    if(type==='gable') checkGable(r);
    const margin=type==='gable'?2:1;
    const foreign=[], unsupported=[];
    let columns=0, filled=0;
    for(let a=x-rx+margin;a<=x+rx-margin;a++) for(let b=z-rz+margin;b<=z+rz-margin;b++) {
        const norm=Math.abs(a-x)+Math.abs(b-z);
        if(type==='basilica' && Math.ceil(norm*.71)>=rx-1) continue;
        if(type==='tower' && norm>1.41*rx) continue;
        columns++;
        if(type==='pavilion' && ![-1,0,1].some(h=>occupied(a,base+h,b))) unsupported.push(index(a,base,b));
        for(let y=base+1;y<eaves;y++) {
            if(!occupied(a,y,b)) continue;
            filled++;
            if(writer(a,y,b)!==owner) foreign.push(index(a,y,b));
        }
    }
    // The tower's open loggias should contain little more than a lamp chain.
    // Their own arcade walls and tree roots share a writer with the loggia.
    const volume=columns*(eaves-base-1);
    if(type==='loggia' && filled*4>=volume)
        report('Crowded loggia',[x,base,z],filled+'/'+volume+' occupied, '+foreign.length+' from other stages');
    else if(foreign.length>=24) {
        const block=largest(foreign);
        if(block.length>=24) report('Foreign structure',xyz(block[0]),block.length+' blocks from '+writer(...xyz(block[0]))+' in '+type);
    }
    if(unsupported.length*3>columns)
        report('Missing pavilion deck',[x,base,z],unsupported.length+'/'+columns+' positions lack floor or adjacent step');
}

let aislePositions=0, stairPositions=0, shellBlocks=0;
function checkDistrict({side,start,axis,end,dx,dz,origin,base,height,stride,floors,shell}) {
    const erased=[], foreign=[], label='district '+side+'/'+axis;
    shellBlocks+=shell.size;
    for(const [key,before] of shell) {
        const [x,y,z]=xyz(key), after=get(x,y,z);
        if(before===after || before.includes('glass') && after.includes('glass')) continue;
        if(!solid(after) || writer(x,y,z)!=='ramparts') erased.push(key);
    }
    // Walk each curved bay in its local coordinates. The stone ribs stand
    // at offsets 3..5 and lights begin at 9. Between them is a three-wide aisle.
    for(let l=0;l<floors;l++) {
        const y0=base+l*height;
        for(let u=start;u<=end;u++) {
            const d=Math.abs(u-axis);
            if(d===3) continue; // parapet at the edge of the staircase
            let open=0;
            for(let v=0;v<(d<3?stride:12);v++) {
                const radius=origin(u)+l*stride+v;
                const x=dx*radius-dz*u, z=dz*radius+dx*u;
                if(d>3) for(let y=y0+1;y<y0+height;y++) {
                    if(occupied(x,y,z) && writer(x,y,z)!=='ramparts') foreign.push(index(x,y,z));
                }
                if(d>3 && (v<6 || v>8)) continue;
                const y=d<3?y0+Math.min(v+1,height):y0;
                const clear=occupied(x,y,z) && [1,2,3].every(k=>!occupied(x,y+k,z));
                if(d<3) {
                    stairPositions++;
                    if(!clear) report('Blocked outer stair',[x,y,z],label);
                } else {
                    aislePositions++;
                    if(clear) open++;
                }
            }
            if(d>3 && open<2) {
                const r=origin(u)+l*stride+7;
                report('Narrow outer aisle',[dx*r-dz*u,y0,dz*r+dx*u],open+'/3 lanes open in '+label);
            }
        }
    }
    for(const [type,keys] of [['Overwritten arcade',erased],['Foreign blocks in arcade',foreign]]) {
        const group=largest(keys);
        if(group.length>=24) report(type,xyz(group[0]),group.length+' connected changes in '+label);
    }
}

assert(rooms.length && districts.length,'Layout did not register its rooms and outer districts');
for(const lot of houses) checkLot(lot);
for(const r of rooms) checkRoom(r);
for(const d of districts) checkDistrict(d);
function cloudClear(x0,x1,z0,z1,y0,y1) {
    for(let x=x0;x<=x1;x++) for(let z=z0;z<=z1;z++) for(let y=y0;y<=y1;y++)
        if(get(x,y,z).startsWith('gytrinket:cloud_'))
            return report('Cloud inside structure',[x,y,z],'volume starts at '+[x0,y0,z0]);
}
for(const {x,z,w,d,y,floors} of houses) cloudClear(x,x+w-1,z,z+d-1,y+1,y+6*floors);
for(const {x,z,rx,rz,base,top} of rooms) cloudClear(x-rx,x+rx,z-rz,z+rz,base+1,top);
cloudClear(-80,-72,-47,-46,33,37);
cloudClear(-77,-75,-60,-51,35,38);
const windows=frontage(get,houses,column);
for(const {x,z,rows} of windows.values()) {
    for(const y of rows) cloudClear(x,x,z,z,y,y);
    const buried=[...rows].filter(y=>occupied(x,y,z) && !/glass|bars|light|lamp|leaves|stairs|slab|fence|wall|lantern|chain/.test(get(x,y,z)));
    // A narrow ledge can cover a pane. A pier sealing repeated storeys is a defect.
    if(buried.length>=5 && Math.max(...buried)-Math.min(...buried)>=6)
        report('Buried window column',[x,Math.min(...buried),z],buried.length+' covered blocks, up to Y'+Math.max(...buried));
}
for(const issue of failures) console.error(issue);
console.log('Outer districts: '+districts.length+' districts, '+shellBlocks+' shell blocks, '+
    aislePositions+' aisle positions, '+stairPositions+' stair positions.');
console.log('Occupancy: '+houses.length+' houses, '+rooms.length+' registered spaces, '+
    windows.size+' street window columns, '+failures.length+' severe findings.');
if(process.argv.includes('--routes')) require('./routes')({get,ground,index,half,lots,layers,skyline});
if(failures.length) process.exitCode=1;
