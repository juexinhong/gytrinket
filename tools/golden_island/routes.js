'use strict';

const assert = require('node:assert/strict');
const fragments = require('./fragments');

// Offline connectivity check, using floor block coordinates rather than feet.
// Approximate slabs and stairs as whole steps. Allow a one-block jump in either
// direction only with overhead space on the low side. No falls or flight.
module.exports = function checkRoutes({get, ground, index, half, lots, layers, skyline=[]}) {
    const visited = new Set(), queue = [];
    const empty = (x,y,z) => {
        const id = get(x,y,z);
        return id==='air' || id.startsWith('light[') || id.startsWith('vine[') || id.endsWith('_carpet');
    };
    function visit(x,y,z) {
        const key = index(x,y,z);
        if (visited.has(key) || Math.abs(x)>=half || Math.abs(z)>=half || y<0 || y>=layers-66) return;
        const base = ground(x,z);
        if (y<base || (y>base && empty(x,y,z))) return;
        if (/_fence|_wall\[|glass_pane|chain|lantern|lightning_rod|flower_pot/.test(get(x,y,z))) return;
        if (!empty(x,y+1,z) || !empty(x,y+2,z)) return;
        visited.add(key);
        queue.push([x,y,z]);
    }
    visit(-9,45,-159);
    const directions = [[0,-1],[1,0],[0,1],[-1,0]];
    for (let i=0;i<queue.length;i++) {
        const [x,y,z] = queue[i];
        for (const [dx,dz] of directions) {
            const a=x+dx, b=z+dz;
            visit(a,y,b);
            if (empty(x,y+3,z)) visit(a,y+1,b);
            if (empty(a,y+2,b)) visit(a,y-1,b);
        }
    }
    const blocked = [];
    function check(x,y,z,name) {
        if(!visited.has(index(x,y,z))) blocked.push(name+' at '+[x,y,z]);
    }

    // Validate every tread in each carved ramp. A route to a nearby house
    // alone would miss a blocked staircase when another road goes around it.
    check(-3,44,-151,'original lookout');
    check(2,46,-146,'guild stair');
    for(let x=-4;x<=-2;x++) for(let z=-3;z>=-32;z--) {
        const y=Math.max(21,Math.min(32,z+38));
        check(x,y,z,'underbridge lane');
        if(z>=-16 && z<=-6) {
            assert.equal(get(x,y,z),'stone_brick_stairs[facing=south]');
            assert(empty(x,y+3,z),'Low underbridge stair at '+[x,y,z]);
        }
    }
    for(let x=-24;x<=-3;x++) check(x,21,-34,'underbridge crossing');
    let steps=0;
    for (let x=1-half;x<half;x++) for (let z=1-half;z<half;z++) {
        const y = ground(x,z)+1;
        if (y>=189 || !get(x,y,z).startsWith('stone_brick_stairs[')) continue;
        check(x,y,z,'street stair');
        steps++;
    }
    const houses = [...lots, ...fragments.houses];
    const occupied = new Set();
    for (const {x,y,z,w,d,front,floors} of houses) {
        for (let u=x;u<x+w;u++) for (let v=z;v<z+d;v++) {
            const key = index(u,0,v);
            assert(!occupied.has(key),'Overlapping lots at '+[u,v]);
            occupied.add(key);
        }
        const turn = ['north','east','south','west'].indexOf(front);
        const [dx,dz] = directions[turn];
        const cx=x+(w-1)/2, cz=z+(d-1)/2;
        const radius = ((turn%2 ? d : w)-1)/2;
        const doorX = cx+dx*((w-1)/2), doorZ = cz+dz*((d-1)/2);
        check(doorX+dx,y,doorZ+dz,'door approach');
        check(doorX-dx,y,doorZ-dz,'doorway');
        // The upper flight ends at local (4,2) on every orientation.
        for (let floor=1; floor<floors; floor++) {
            check(doorX-2*dx-dz*(4-radius), y+6*floor, doorZ-2*dz+dx*(4-radius),'upper landing');
        }
    }
    for(const [x,y,z,dir] of skyline) {
        check(x,y,z,'skyline');
        if(dir) assert(get(x,y,z).startsWith('stone_brick_stairs[facing='+dir+']'),
            'Missing '+dir+' skyline stair at '+[x,y,z]+' got '+get(x,y,z));
    }
    const floors=require('./tower').floors;
    for (const y of floors) check(-76,y,2,'tower floor');
    for (const y of [192,212,232]) check(-73,y,9,'crown balcony');
    // Verify width, travel direction and clearance along each full flight.
    // A reachable end point alone can be reached by jumping or a side route.
    let towerSteps=0;
    function stair(cx,cz,i,s,d,y,dir) {
        const [dx,dz]=directions[i%4];
        const x=cx+dx*d-dz*s, z=cz+dz*d+dx*s;
        const facing=['north','east','south','west'][dir%4];
        assert(get(x,y,z).startsWith('stone_brick_stairs[facing='+facing+','),
            'Missing '+facing+' stair at '+[x,y,z]+' found '+get(x,y,z));
        check(x,y,z,'tower stair');
        for(let h=1;h<=3;h++) assert(empty(x,y+h,z),'Low stair ceiling at '+[x,y+h,z]);
        towerSteps++;
    }
    for(let j=0;j<2*(floors.length-1);j++) {
        for(let d=6;d<=8;d++) for(let k=0;k<10;k++)
            stair(-76,2,j,k-5,d,floors[0]+10*j+k+1,j+1);
    }
    for(let j=0;j<12;j++) {
        for(let d=3;d<=4;d++) for(let k=0;k<5;k++)
            stair(-70,16,j,k-2,d,floors.at(-1)+5*j+k+1,j+1);
    }
    // North gate stairways, the roads below the bridges, and all bridge spans.
    for(const sign of [-1,1]) {
        const face=sign>0 ? 1:3;
        for(let k=1;k<=12;k++) for(let w=-1;w<=1;w++) {
            stair(-76,2,0,sign*(8+k),39+w,32+k,face);
            stair(-76,2,face,w,19+k,52+k,face);
        }
        for(let k=1;k<=8;k++) for(let w=-1;w<=1;w++) {
            stair(-76,2,0,sign*(23+w),37-k,44+k,2);
        }
        const drops=sign>0 ? [47,60,73,86] : [44,51,58,65];
        const last=sign>0 ? 94 : 70;
        let h=64;
        for(let d=32;d<=last;d++) {
            const step=drops.some(p=>p<=d && d<p+3);
            for(let w=-3;w<=3;w++) {
                if(step) stair(-76,2,face,w,d,h,face+2);
                else check(-76+sign*d,h,2+w,'upper viaduct');
            }
            if(step) h--;
        }
        assert.equal(h,52);
    }
    check(14,32,-96,'bookseller entrance');
    for(let i=0;i<=7;i++) check(9+i,Math.min(26+i,32),-101,'bookseller stair');
    for(let i=0;i<=7;i++) {
        for(let v=1;v<=3;v++) check(9+i,Math.min(32+i,38),v-103,'upper bindery');
        for(let v=9;v<=11;v++) check(15-i,Math.min(38+i,44),v-103,'reading room');
    }
    for(let i=0;i<=9;i++) for(let v=-80;v<=-78;v++)
        check(-61+i,44+Math.min(i,8),v,'outside library stair');
    // Check the three changes in height on the suspended causeway and the
    // stairs turning south towards the portal. The two carved rails sit outside
    // this clear centre line.
    let bridgeSteps=0;
    function deckCheck(x,y,z,dir) {
        check(x,y,z,'bridge causeway');
        if(!dir) return;
        const tread=get(x,y,z);
        assert(tread.startsWith('stone_brick_stairs[facing='+dir+']'),
            'Missing '+dir+' bridge stair at '+[x,y,z]+' found '+tread);
        assert(empty(x,y+3,z),'Low suspended street ceiling at '+[x,y,z]);
        bridgeSteps++;
    }
    for(let x=-139;x<=16;x++) {
        const h=fragments.deck(x);
        const dir=fragments.deck(x-1)<h ? 'east' : fragments.deck(x+1)<h ? 'west' : '';
        for(let z=-66;z<=-62;z++) deckCheck(x,h,z,dir);
    }
    for(let z=-85;z<=-68;z++) {
        const h=fragments.approach(z);
        for(let x=13;x<=17;x++) deckCheck(x,h,z,z<=-70?'south':'');
    }
    for(let z=-64;z<=-45;z++) {
        const h=fragments.northDeck(z);
        for(let x=-80;x<=-72;x++) deckCheck(x,h,z,fragments.northDeck(z-1)<h ? 'south':'');
    }
    assert.equal(bridgeSteps,(16+4+28+16)*5+12*9);
    for(let s=-3;s<=3;s++) {
        for(let d=9;d<=34;d++) for(const sign of [-1,1])
            check(-76+d*sign,112,2+s,'high bridge entry');
        for(let d=9;d<=47;d++) check(-76+s,72,2-d,'north gallery');
    }
    let libraries=0;
    for (const {x,width,bottom} of fragments.streets) {
        const lift=fragments.deck(x)-32;
        for (let a=x-width;a<=x+width;a++)
            for (let z=-67;z<=-61;z++) check(a,32+lift,z,'suspended street');
        for (let y=24+lift;y>=bottom+lift;y-=8) {
            const sign = y===16+lift ? -1 : 1;
            for (const z of sign<0 ? [-73,-72,-71] : [-70,-69,-68]) {
                check(x-5*sign,y,z,'library landing');
                for (let i=0;i<8;i++) check(x+(i-4)*sign,y+1+i,z,'library stair');
                check(x+4*sign,y+8,z,'street landing');
            }
            libraries++;
        }
    }
    assert(!blocked.length,'Unreachable ('+blocked.length+'): '+blocked.slice(0,40).join(', '));
    const rampSteps=skyline.filter(([, , , facing])=>facing).length;
    console.log('Routes verified for '+houses.length+' houses, '+steps+' street steps, '+libraries+' libraries, '+
        floors.length+' tower floors, '+towerSteps+' tower stair blocks, '+bridgeSteps+' causeway steps, '+
        skyline.length+' high road positions ('+rampSteps+' steps) and three crown balconies.');
};
