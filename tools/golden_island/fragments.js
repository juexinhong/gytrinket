'use strict';

const {glass, star, paneX, paneZ, starX, starZ, gilded} = require('./glazing');
const town = require('./town');
const brick = 'stone_bricks', trim = 'polished_andesite', carved = 'chiseled_stone_bricks';
const timber = 'stripped_dark_oak_log', beam = timber + '[axis=x]';
const fence = 'dark_oak_fence[east=true,west=true]';
// Both open libraries are visible below the bridge even from the low gate.
// The wide landings span the complete fragments. Between them, steps alternate
// with level treads. The junction has a separate north-south flight to the tower.
function deck(x) {
    if (x>=-26) return 48+Math.min(16,Math.max(0,15-x));
    if (x>=-82) return 64-Math.min(4,Math.floor((-x-26)/3));
    return 60-Math.min(28,Math.floor((-x-82)*2/3));
}
const northDeck = z=>60+Math.min(12,Math.max(0,z+58));
const approach = z=>32+Math.min(16,Math.max(0,z+86));

// The open stair from the bindery bends west on a square landing. The lower
// street continues underneath it, so both banks still have a level promenade.
function approachStair({set}) {
    for (let z=-85;z<=-61;z++) {
        const y=approach(z), onSlope=z<=-70, end=z===-61;
        for(let x=12;x<=18;x++) {
            const rail=x===18 || x===12 && z<-67 || end;
            if(!rail && !onSlope && x<17 && z>=-67) continue;
            for(let h=1;h<=3;h++) set(x,y+h,z,'air');
            set(x,y,z,rail ? trim : onSlope ? 'stone_brick_stairs[facing=south]' :
                (x+z)%7===0 ? carved : brick);
            for(let h=y-1;h>Math.max(32,y-3);h--) set(x,h,z,rail?trim:brick);
            if(rail) {
                const post=z===-85 || z===-67 || (z+85)%6===0;
                set(x,y+1,z,post ? carved:'smooth_stone_slab');
                if(post) set(x,y+2,z,'lantern');
            }
            if(x===18 || x===12 && z<-67) {
                const pier=Math.min(Math.abs(z+78),Math.abs(z+69),Math.abs(z+61));
                for(let h=y-3;h>=Math.max(33,pier<1 ? 33:y-7+2*pier);h--)
                    set(x,h,z,h===y-4?carved:brick);
            }
        }
    }
    // Clear the old parapet where the last stair meets the landing.
    for(let x=15;x<=17;x++) for(let z=-69;z<=-62;z++)
        for(let h=49;h<=51;h++) set(x,h,z,'air');
}
const houses = [
    {x:-18, y:deck(-14), z:-59, w:13, d:13, front:'north', seed:7, floors:1, ruin:false},
    {x:-54, y:deck(-56), z:-59, w:9, d:11, front:'north', seed:5, floors:1, ruin:false}
];
const streets = [{x:-14,width:12,bottom:24}, {x:-56,width:14,bottom:16}];

module.exports = function buildFragments(world) {
    for (const street of streets) fragment(world,street);
    town(world,houses);
    approachStair(world);
    gildedRail(world);
};
// A continuous pale edge links the two landings. The gilt lamps get farther
// apart over the fissures, so their line still reads below the taller bridge.
function gildedRail({set,get}) {
    for(let x=-135;x<=12;x++) {
        if(streets.some(({x:cx,width})=>Math.abs(x-cx)<=width) || (x>=-82 && x<=-71)) continue;
        const y=deck(x), line=-67, n=Math.abs(x+27)%8, post=n===0;
        set(x,y,line,'smooth_quartz');
        set(x,y+1,line,post ? carved:'smooth_stone_slab');
        set(x,y+2,line,post ? 'gold_block':'air');
        if(post) {
            set(x,y+3,line,gilded);
            set(x,y+4,line,'polished_blackstone_slab');
            set(x,y+3,line-1,'iron_bars[east=true,west=true]');
        }
        if(get(x,y,line-1)==='air') set(x,y,line-1,'smooth_quartz_slab[type=top]');
        if(get(x,y+1,line-1)==='air' && x%3===0) set(x,y+1,line-1,'light[level=13]');
        if(post) {
            set(x,y-1,line-1,carved);
            set(x,y-1,line,trim);
            // Keep the ironwork under the projecting corbel, clear of the arch.
            if(get(x,y-2,line-1)==='air' && get(x,y-3,line-1)==='air') {
                set(x,y-2,line-1,'chain');
                set(x,y-3,line-1,'lantern[hanging=true]');
            }
        }
    }
    for(const {x,y,w,z} of houses) {
        const cx=x+(w-1)/2;
        for(const sign of [-1,1]) {
            const u=cx+sign*2;
            for(let k=1;k<=8;k++) {
                if(w===9 && k>7) continue;
                set(u,y+k,z,k===1||k===6 ? carved:k===7?'smooth_stone':trim);
            }
            set(u,y+8,z,'gold_block');
            set(u,y+9,z,'lantern');
            set(u,y+1,z-1,carved);
            set(u,y+2,z-1,'lantern');
            for(let k=2;k<=4;k++) {
                const bay=cx+sign*(w>9?4:3);
                set(bay,y+k,z,k===4 ? starX : paneX);
                // Open the old inset behind this projecting sash.
                set(bay,y+k,z+1,'air');
            }
        }
        // One tall dormer over the doors, with a deeply inset central light.
        for(let u=-1;u<=1;u++) {
            set(cx+u,y+6,z,trim);
            for(let k=7;k<=9;k++) set(cx+u,y+k,z,u!==0?brick:k===9?star:glass);
            set(cx+u,y+10-Math.abs(u),z,u===0?'smooth_stone':'stone_brick_stairs[facing='+(u<0?'east':'west')+']');
        }
    }
}

module.exports.houses = houses;
module.exports.streets = streets;
module.exports.deck = deck;
module.exports.northDeck = northDeck;
module.exports.approach = approach;

// North lies at v=0, looking into the section. Preserve all seven lanes at
// v=9..15 on the causeway. The three-wide flights turn on the outside landings.
function fragment({set,get,room}, {x:cx,width,bottom}) {
    const lift = deck(cx)-32;
    const put = (u,h,v,id) => set(cx+u,h+lift,v-76,id);
    const read = (u,h,v) => get(cx+u,h+lift,v-76);
    const deep = bottom===16;
    function noise(x,y,z) {
        let n = Math.imul(x+cx,73856093) ^ Math.imul(y,19349663) ^ Math.imul(z,83492791);
        n = Math.imul(n ^ (n>>>13),0x45d9f3b);
        return (n>>>0)/4294967296;
    }
    function rock(u,h,v) {
        const n = noise(u,h,v);
        return n<.12 ? 'cracked_stone_bricks' : n<.2 ? 'mossy_stone_bricks' :
            n<.37 ? 'andesite' : n<.44 && h<bottom ? 'tuff' : brick;
    }
    // Fractured masonry converges into two spurs below the lowest floor.
    for (let u=-width;u<=width;u++) for (let v=0;v<=29;v++) {
        const dist = Math.hypot(u, v-10);
        const fissure = Math.abs(u + (deep ? -2 : 2) - .4*(v-4)) < 1.1;
        const low = bottom - (deep ? 10 : 9) + dist + 4*noise(u,0,v) + (fissure ? 4 : 0);
        for (let h=32;h>=Math.floor(low);h--) {
            const inset = Math.max(0,bottom-h);
            const chips = h<bottom ? noise(u,0,v)*2 : 0;
            const edge = Math.abs(u) + .31*Math.max(0,Math.abs(v-12)-5) + chips;
            if (edge > width+1.8-(32-h)*.225-inset*.48-noise(u,h>>1,v)) continue;
            if (v>29-.52*(32-h) || v<inset*.48 || (v<2 && Math.abs(u)<width-3)) continue;
            put(u,h,v,rock(u,h,v));
        }
        if (Math.abs(u) + .25*Math.max(0,Math.abs(v-12)-5)>width || v<2) continue;
        put(u,32,v,v===9 || v===15 ? trim : noise(u,32,v)<.12 ? 'andesite' : brick);
        if (v>=9 && v<=15) for (let y=33;y<=35;y++) put(u,y,v,'air');
    }
    // Lamp posts frame the two street ends. The sunken stair starts on the
    // north side so the smaller roof never hides the tower entrance.
    function rail(left,right,v) {
        for (let u=left;u<=right;u++) {
            const post = u===left || u===right || u%5===0;
            put(u,32,v,v===2 ? 'smooth_quartz':trim);
            put(u,33,v,post ? carved : v===2 ? 'smooth_stone_slab' : fence);
            if (post) {
                const jewel=v===2 && u!==0 && (u%10 || u===right);
                put(u,34,v,jewel?'gold_block':u===0?'smooth_stone_slab':'lantern');
                if(jewel) put(u,35,v,'lantern');
            }
        }
    }
    rail(2-width,width-2,2);
    rail(-5,4,5);
    if (deep) rail(4-width,width-4,28);
    for (const s of [-1,1]) {
        for (const v of [8,16]) {
            put(s*width,33,v,trim);
            put(s*width,34,v,'lantern');
        }
        const edge = s*(width-1);
        for (const v of [5,17]) {
            for (let h=26;h<=31;h++) put(edge,h,v,h===31 ? carved : trim);
            put(edge,25,v,'stone_brick_stairs[half=top,facing='+(s<0?'east':'west')+']');
            put(edge,32,v,brick);
        }
    }

    function library(base) {
        const r = width-2-(24-base)/4, back = r+6;
        const front = base===24 ? 2 : 0;
        room?.({type:'library',x:cx,z:(front+back)/2-76,base:base+lift,rx:r,rz:(back-front)/2,top:base+lift+8});
        const beamZ = timber+'[axis=z]';
        for (let u=-r;u<=r;u++) for (let v=front;v<=back;v++) {
            const face = Math.abs(u)===r || v===back;
            put(u,base,v,v===front ? (u%4 ? trim : carved) : face ? rock(u,base,v)
                : v<=5 ? 'oak_planks' : 'spruce_planks');
            for (let k=1;k<=7;k++) put(u,base+k,v,face ? rock(u,base+k,v) : 'air');
            if (v===front || v===back-1) put(u,base+7,v,beam);
            else if (v===5 || v===10) put(u,base+7,v,'stripped_oak_log[axis=x]');
        }
        function shelf(u,v) {
            put(u,base+1,v,'oak_planks');
            for (let k=2;k<=4;k++) put(u,base+k,v,'bookshelf');
            put(u,base+5,v,'spruce_slab');
        }
        function lamp(u,v) {
            put(u,base+1,v,'oak_stairs[half=top,facing=south]');
            put(u,base+2,v,'lantern');
        }
        for (let u=2-r;u<=r-2;u++) {
            if (u%5) shelf(u,back-1);
            else {
                put(u,base+1,back-1,'crafting_table');
                put(u,base+2,back-1,'lantern');
            }
        }
        for (const side of [-1,1]) {
            const col=side*(r-1);
            const outward = side<0 ? 'west' : 'east';
            // Timber end frames, a warm window and the stacks near the breach.
            for (let v=front;v<back;v++) put(col,base+7,v,beamZ);
            for (const v of [front,9]) {
                for (let k=1;k<=7;k++) put(col,base+k,v,k===1 ? carved : timber);
                // Carry the second brace and its chain back to the post.
                if(v===9) for(let j=1;j<=3;j++) put(col-j*side,base+7,v,beam);
                for (let j=1;j<=2;j++)
                    put(col-j*side,base+4+j,v,'oak_stairs[half=top,facing='+outward+']');
                put(col-3*side,base+6,v,'chain');
                put(col-3*side,base+5,v,'lantern[hanging=true]');
            }
            for (let k=2;k<=5;k++) put(side*r,base+k,7,k===5 ? starZ : paneZ);
            const edge = r-2;
            for (let i=0;i<3 && edge-i>=6;i++) shelf(side*(edge-i),front+2);
            lamp(side*edge,front);
            for (const v of [6,8]) shelf(col,v);
            put(col,base+1,7,'oak_slab[type=top]');
            for (let i=0;i<3;i++) put(side*(3+i),base+1,back-4,'oak_stairs[half=top,facing=south]');
            put(3*side,base+2,back-4,'flower_pot');
            put(5*side,base+2,back-4,'lantern');
            put(4*side,base+1,back-3,'spruce_stairs[facing=south]');
        }
        // A projecting reading balcony marks each exposed floor. Keep the
        // upper landing flush with the wall and extend the lower terraces.
        const balcony = base===24 ? 1 : 0;
        for (let u=-r+2;u<=r-2;u++) {
            put(u,base,balcony,u%4 ? 'oak_planks' : beamZ);
            if (u%4===0) put(u,base-1,balcony,'dark_oak_stairs[facing=south,half=top]');
        }
        const desk = base===16 ? -1 : 1;
        for (let u=desk-1;u<=desk+1;u++) put(u,base+1,balcony,'oak_stairs[half=top,facing=south]');
        put(desk-1,base+2,balcony,'flower_pot');
        put(desk+1,base+2,balcony,'lantern');
        for (let k=1;k<=7;k++) put(-3*desk,base+k,front,k===5 ? gilded : timber);
        if (base!==24) {
            // Detached rafters return into the front wall of the floor above.
            for (const u of [1-r,-3*desk,r-1]) {
                for (let v=0;v<=2;v++) put(u,base+7,v,beamZ);
            }
        }
        put(0,base+7,back-3,'chain');
        put(0,base+6,back-3,'chain');
        put(0,base+5,back-3,'lantern[hanging=true]');
    }
    for (let base=24;base>=bottom;base-=8) library(base);

    // Switchbacks alternate between the front and the inner aisle. Leave the
    // first four treads under the landing, with at least three blocks above.
    for (let base=24;base>=bottom;base-=8) {
        const east=base!==16, sign=east ? 1 : -1, v0=east ? 6 : 3;
        for (let t=0;t<8;t++) for (let v=v0;v<v0+3;v++) {
            const u=sign*(t-4), h=base+t+1;
            put(u,h,v,'oak_stairs[facing='+(east?'east':'west')+']');
            if (t) put(u,h-1,v,'dark_oak_stairs[half=top,facing='+(east?'west':'east')+']');
            for (let k=h+1;k<=base+7+(t>=4?1:0);k++) put(u,k,v,'air');
        }
    }
    // The two houses broke away at different heights. One exposes a single
    // bookseller beneath the roof, the larger one retains a public stair
    // along the open north face and the reading balcony below it.
    const vine='azalea_leaves[persistent=true]';
    function shelf(from,to,h,v) {
        for(let u=from;u<=to;u++) {
            const edge=u===from||u===to;
            for(let k=1;k<=6;k++) put(u,h+k,v,edge?timber:k===6||k===1?beam:'bookshelf');
            put(u,h+7,v,beam);
        }
    }
    function jetty(from,to,h,start,stop) {
        for(let u=from;u<=to;u++) for(let v=start;v<=stop;v++) {
            put(u,h,v,v===start ? u%4?trim:carved : u%4?'oak_planks':timber+'[axis=z]');
            if(v===start&&u%3===0) put(u,h-1,v,'dark_oak_stairs[facing=south,half=top]');
            if(v===start && (u===from || u===to)) {
                put(u,h+1,v,carved);
                put(u,h+2,v,'lantern');
            }
        }
    }
    // Each reading room has a large amber pendant, offset from the aisle.
    // Keep three clear blocks over the floor and fix the chain to a beam.
    function pendant(u,h,v) {
        put(u,h+7,v,beam);
        put(u,h+6,v,'chain');
        put(u,h+5,v,gilded);
    }
    if (!deep) {
        // The eastern bay is still walled in. A thin angled stone rib marks
        // the break and disappears in a long, irregular trail of ivy.
        for(let u=4;u<=10;u++) {
            const h=25+Math.floor((u-4)*.77);
            const v=1+Math.floor((u-4)/3);
            for(let j=23;j<=h;j++) put(u,j,v,j===h ? carved:rock(u,j,v));
            put(u,h+1,v,'smooth_stone_slab');
            if(u%2) for(let j=0;j<3+(u*3)%7;j++) put(u,h-j,v-1,j<2?vine:'vine[south=true]');
        }
        jetty(-7,3,24,-1,2);
        shelf(-8,-4,24,3);
        for(let u=-2;u<=1;u++) put(u,25,0,'oak_stairs[half=top,facing=south]');
        put(-2,26,0,'lantern');
        put(1,26,0,'flower_pot');
        for(let v=0;v<=2;v++) put(2,31,v,timber+'[axis=z]');
        for(let u=-6;u<=3;u++) put(u,31,0,beam);
        for(let u=-6;u<=2;u+=4) put(u,30,1,'dark_oak_stairs[facing=south,half=top]');
        for(let v=0;v<=2;v++) put(-6,31,v,timber+'[axis=z]');
        pendant(1,24,0);
        put(-5,25,1,'lectern[facing=west]');
        put(-4,25,1,'barrel[facing=north]');
        for(let h=23;h>=17;h--) {
            const radius=8-(24-h);
            for(let x=-radius;x<=radius;x++) for(let v=1;v<=4;v++)
                put(x,h,24-h+v-2,noise(x,h,v)>.8?'tuff':rock(x,h,v));
        }
    } else {
        // A corner column and angled beam carry the upper reading room.
        shelf(-9,-5,24,3);
        shelf(3,8,16,2);
        jetty(-9,2,16,-4,0);
        jetty(3,9,24,-4,1);
        for(let v=-4;v<=-2;v++) for(let j=0;j<8;j++) {
            const x=-4+j, h=17+j;
            put(x,h,v,'oak_stairs[facing=east]');
            put(x,h-1,v,'dark_oak_stairs[half=top,facing=west]');
            for(let k=h+1;k<=h+4;k++) put(x,k,v,'air');
        }
        // Vary the depth of the cut and retain the bookshelf behind the
        // upper landing. The stair and both of its landings stay open.
        for(let x=5;x<=8;x++) {
            for(let h=25;h<=30;h++) put(x,h,1,x===5||x===8 ? timber:h===30 || h===25?beam:'bookshelf');
            if(x!==8) put(x,25,0,'oak_stairs[half=top,facing=south]');
        }
        for(let x=4;x<=8;x++) for(let h=25;h<=28;h++) for(let v=-3;v<=-1;v++) put(x,h,v,'air');
        put(6,26,0,'lantern');
        for(let x=-11;x<=-6;x++) for(let h=17;h<=30;h++) {
            const k=Math.floor((30-h)/3);
            if(x<k-10) continue;
            if(h===24 || h===30) put(x,h,0,beam);
            else if(x===-6 || x===-9) put(x,h,0,timber);
            else if(h<=23 && h>=18) put(x,h,0,h===23 ? starX : paneX);
        }
        for(let h=25;h<=31;h++) put(9,h,-3,h===25?carved:timber);
        for(let v=-4;v<=2;v++) {
            put(9,31,v,timber+'[axis=z]');
            put(6,31,v,timber+'[axis=z]');
        }
        for(let x=4;x<=9;x++) put(x,31,-4,beam);
        put(8,30,-4,'dark_oak_stairs[facing=east,half=top]');
        put(7,30,-4,'dark_oak_stairs[facing=east,half=top]');
        put(8,29,-4,'oak_stairs[facing=east,half=top]');
        for(let x=4;x<=9;x++) {
            put(x,32,-4,x===4||x===9 ? carved:'smooth_quartz_slab');
            if(x===4||x===9) put(x,33,-4,'lantern');
        }
        pendant(5,24,-4);
        for(let v=-3;v<=0;v++) put(-5,23,v,timber+'[axis=z]');
        for(let x=-8;x<=-5;x++) put(x,23,-2,beam);
        for(let i=1;i<=2;i++) put(-5-i,20+i,-2,'oak_stairs[facing=west,half=top]');
        pendant(-5,16,-2);
        for(let h=17;h<=23;h++) put(-8,h,-2,h===17 ? carved:timber);
        put(-7,17,-2,'lectern[facing=south]');
        put(-7,17,-3,'spruce_stairs[facing=north]');
        for(let v=-3;v<=1;v++) for(let h=17;h<=23;h++)
            put(9,h,v,v===-3?trim:rock(9,h,v));
        for(let u=-8;u<=6;u++) {
            const depth=Math.floor(10-Math.abs(u+1)*1.3+noise(u,12,4)*2);
            for(let i=1;i<=depth;i++) for(let v=-3;v<=2;v++)
                put(u,16-i,v+Math.floor(i*.56),rock(u,16-i,v));
        }
        for(const [u,n] of [[-10,8],[-9,14],[9,11],[10,9],[8,5]]) {
            for(let k=0;k<n;k++) {
                const x=u-Math.sign(u)*Math.floor(k/5);
                put(x,30-k,-1,k<2 || k%4?vine:'vine[south=true]');
            }
        }
    }
    for (const s of [-1,1]) {
        const x = s*(width-1);
        const knee = s*6;
        put(knee,bottom-1,0,carved);
        put(knee-s,bottom-1,0,'stone_brick_stairs[half=top,facing='+(s<0?'west':'east')+']');
        put(knee,bottom-2,0,'mossy_stone_bricks');
        const tail = s<0 ? 4 : 2;
        for (let i=1;i<=tail;i++) put(knee,bottom-2-i,0,'chain');
        put(knee,bottom-3-tail,0,'lantern[hanging=true]');
        for (let i=0;i<5;i++) {
            const u = s*(width-i-1);
            const v = 3+Math.floor(noise(i,s,1)*5);
            const h = bottom - 2*i - 2;
            put(u,h,v,rock(u,h,v));
            put(u,h-1,v,i%2 ? 'stone_brick_slab[type=top]' : 'cracked_stone_bricks');
        }
        for (let h=31;h>=bottom+1;h--) {
            const u = x-s*Math.floor((31-h)/4);
            put(u,h,3,rock(u,h,3));
            put(u,h,2,'vine[south=true]');
            if (noise(u,h,9)>.22) {
                put(u,h,1,'azalea_leaves[persistent=true]');
                if (h%3===1) put(u-s,h,1,'flowering_azalea_leaves[persistent=true]');
            }
        }
        for (let i=0;i<5;i++) {
            const u=s*(width-1-Math.floor(noise(i,s,7)*4));
            const v=2+Math.floor(noise(s,i,8)*9);
            const h=bottom-3-2*i-Math.floor(noise(i,s,3)*2);
            if (read(u,h,v)==='air') put(u,h,v,rock(u,h,v));
            if (i%2===0) {
                put(u+s*4,h,0,rock(u,h,0));
                put(u+s*4,h-1,0,'stone_brick_slab[type=top]');
            }
        }
    }
}
