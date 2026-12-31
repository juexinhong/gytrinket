'use strict';

const {glass, star, paneX, paneZ, starX, starZ, gilded} = require('./glazing');
// A bookseller cut into the north bank. The east door opens onto the upper
// street. The public stair climbs towards +X along the exposed north wall.
module.exports = function buildAnnex({set,get,ground,terrain,room}) {
    room?.({type:'annex',x:12.5,z:-96,base:26,rx:6.5,rz:7,top:56});
    const put = (x,y,v,id) => set(x,y,v-103,id);
    const read = (x,y,v) => get(x,y,v-103);
    const brick='stone_bricks', trim='polished_andesite', carved='chiseled_stone_bricks';
    const post='stripped_dark_oak_log', beam=post+'[axis=x]', joist=post+'[axis=z]';
    const cap='smooth_stone_slab', tile='deepslate_tiles', oak='oak_planks';
    const leaves='azalea_leaves[persistent=true]';
    function masonry(x,y,v) {
        const n=(x*17+y*31+v*13+x*v)%29;
        return n<3 ? 'cracked_stone_bricks' : n<6 ? 'andesite' :
            (n===8 || n===9) ? 'mossy_stone_bricks' : brick;
    }
    // Remove the plaza cap and old retaining blocks before carving the shop.
    // At the cliff edge, each projecting course bears on the one behind it.
    for (let x=6;x<=19;x++) for (let v=0;v<=16;v++) {
        const shelf=x>=9 ? 25 : 25-3*(9-x);
        if (x>=9) terrain(x,v-103,25);
        else if (ground(x,v-103)>shelf) terrain(x,v-103,shelf);
        for (let y=26;y<=35;y++) put(x,y,v,'air');
        if (x<=9) {
            const start=x===9 ? 5 : 24-(x-6)*4;
            for (let y=start;y<=25;y++)
                put(x,y,v,y===25 || y%6===0 ? trim : masonry(x,y,v));
            if (x<9) put(x,start-1,v,'stone_brick_stairs[half=top,facing=east]');
        }
        const edge=x===6 || v===0;
        put(x,26,v,edge ? trim : x>=18 || v>=14 ? brick : v<=4 ? oak : 'spruce_planks');
        if (v>=4 || x>=16) {
            put(x,32,v,x===6 || v===4 ? trim : v>=14 || x>=17 ? masonry(x,32,v) : 'spruce_planks');
        }
    }
    // Lower bindery, a stone spine and a row of recessed amber windows.
    for (let y=27;y<=31;y++) {
        for (let x=6;x<=19;x++) put(x,y,14,masonry(x,y,14));
        for (let v=0;v<14;v++) {
            put(19,y,v,masonry(19,y,v));
            if (v>=4) put(7,y,v,v%4===1 && y>=28 && y<=30 ?
                paneZ : masonry(7,y,v));
            if (v<4) put(16,y,v,masonry(16,y,v));
        }
    }
    for (const x of [7,12,17]) for (let y=27;y<=31;y++) {
        put(x,y,13,y===27 ? carved : post);
    }
    for (let x=8;x<=16;x++) if (x!==12) {
        for (let y=27;y<=30;y++) put(x,y,13,y===27 ? oak : 'bookshelf');
    }
    for (const x of [8,9,10,14,15]) {
        for (let y=27;y<=30;y++) put(x,y,6,y===27 ? 'spruce_planks' : 'bookshelf');
        put(x,31,6,beam);
    }
    for (let x=7;x<=18;x++) {
        put(x,31,4,beam);
        put(x,31,12,beam);
    }
    for (let x=7;x<=10;x++) put(x,31,1,beam);
    for (let v=1;v<=4;v++) put(7,31,v,joist);
    for (let y=27;y<=31;y++) put(7,y,1,y===27 ? carved : post);
    put(8,27,4,'crafting_table');
    put(9,27,4,'oak_stairs[half=top,facing=south]');
    put(9,28,4,'lantern');
    put(8,30,1,'lantern[hanging=true]');
    put(13,30,12,'chain');
    put(13,29,12,'lantern[hanging=true]');
    for (let x=10;x<=13;x++) put(x,27,10,'oak_stairs[half=top,facing=south]');
    put(10,28,10,'flower_pot');
    put(12,28,10,'lantern');
    put(17,27,6,'cartography_table');
    put(17,27,8,'lectern[facing=west]');

    // The stairs are deliberately outside the two floor plates. The amber
    // risers and the dark stringer are in full profile from the arrival ledge.
    for (let i=0;i<6;i++) for (let v=1;v<=3;v++) {
        put(10+i,27+i,v,'oak_stairs[facing=east]');
        if(i) put(10+i,26+i,v,'dark_oak_stairs[facing=west,half=top]');
    }
    for (let x=6;x<=9;x++) {
        put(x,27,0,x===6 || x===9 ? carved : 'stone_brick_slab');
    }
    for (let x=16;x<=19;x++) put(x,33,0,x===16 ? carved : 'stone_brick_slab');
    put(16,34,0,'lantern');

    // A staggered, projecting gallery over the stairs. The bay on the
    // right is lower than the tall window adjoining the main street.
    for (let x=7;x<=11;x++) {
        put(x,32,3,x===7 || x===11 ? carved : 'smooth_stone_slab[type=top]');
        if (x%3===1) put(x,31,3,'dark_oak_stairs[half=top,facing=south]');
    }
    for (let h=33;h<=37;h++) {
        for (let x=7;x<=18;x++) put(x,h,13,masonry(x,h,13));
        for (let v=4;v<=13;v++) {
            if (v>=9 || v===4) put(7,h,v,masonry(7,h,v));
            if (v<6 || v>9) put(18,h,v,masonry(18,h,v));
        }
        for (let x=15;x<=18;x++) {
            const light=x===16 && h>33 && h<37;
            put(x,h,4,light ? paneX : masonry(x,h,4));
        }
    }
    for (const x of [7,15,18]) for (let h=33;h<=37;h++) {
        put(x,h,4,h===33 || h===37 ? carved : x===15 ? post : trim);
    }
    for (let x=7;x<=18;x++) {
        put(x,37,4,beam);
        put(x,37,10,beam);
        for (let v=5;v<=13;v++) put(x,38,v,'dark_oak_planks');
    }
    for (let v=3;v<=13;v++) put(7,37,v,joist);
    put(8,36,4,'oak_stairs[facing=west,half=top]');
    put(14,36,4,'oak_stairs[facing=east,half=top]');
    put(16,36,3,'stone_brick_stairs[facing=south,half=top]');
    for (const x of [9,10,11,12]) {
        for (let h=33;h<=36;h++) put(x,h,7,h===33 ? 'spruce_planks' : 'bookshelf');
        put(x,37,7,beam);
    }
    for (let x=8;x<=17;x++) {
        put(x,33,12,'spruce_planks');
        for (let h=34;h<=36;h++) put(x,h,12,x%4 ? 'bookshelf' : post);
    }
    for (let x=8;x<=10;x++) put(x,33,4,'oak_stairs[facing=south,half=top]');
    put(8,34,4,'flower_pot');
    put(10,34,4,'lantern');
    put(13,36,4,'chain');
    put(13,35,4,'lantern[hanging=true]');
    put(15,36,10,'lantern[hanging=true]');
    for (let v=5;v<=8;v++) put(7,33,v,'spruce_fence[north=true,south=true]');
    for (let v=8;v<=10;v++) for (let x=10;x<=13;x++) put(x,33,v,'blue_carpet');

    // The bindery continues up the cliff. The first new stair is exposed
    // above its older counterpart. The upper flight turns behind the stacks.
    for(const base of [38,44]) {
        const upper=base===44;
        const edge=upper?2:3;
        for(let x=6;x<=19;x++) for(let v=edge;v<=14;v++) {
            const wall=x===6 || x===19 || v===14;
            put(x,base,v,wall ? trim : v===edge ? (x%4===3 ? carved:oak):'spruce_planks');
            for(let i=1;i<=5;i++) {
                const lintel=i===5 && (v===edge || v===7 || v===13);
                const id=wall ? masonry(x,base+i,v) : lintel ? beam : 'air';
                put(x,base+i,v,id);
            }
            if(wall && v%5===0 && v<14)
                for(let i=2;i<=4;i++) put(x,base+i,v,i===4 ? starZ : paneZ);
        }
        for(const x of [7,13,18]) for(let h=1;h<=5;h++) {
            const postX=!upper && x===13 ? 12:x;
            put(postX,base+h,edge,h===1 ? carved:post);
            if(h===4) for(const sign of [-1,1]) put(postX+sign,base+h,edge,
                'oak_stairs[half=top,facing='+(sign<0?'east':'west')+']');
        }
        for(let x=7;x<=17;x++) {
            const v=x<13 ? 6:13;
            for(let i=1;i<=4;i++) put(x,base+i,v,i===1?oak:x%5?'bookshelf':post);
            put(x,base+5,v,beam);
        }
        for(let x=8;x<12;x++) put(x,base+1,edge,'oak_stairs[half=top,facing=south]');
        put(8,base+2,edge,'flower_pot');
        put(11,base+2,edge,'lantern');
        for(const x of [9,15]) {
            if(upper && x===15) {
                put(13,base+4,7,'lantern[hanging=true]');
            } else {
                put(x,base+5,edge+1,joist);
                put(x,base+4,edge+1,'chain');
                put(x,base+3,edge+1,'lantern[hanging=true]');
            }
        }
        if(upper) {
            for(let x=13;x<=19;x++) {
                const k=Math.abs(x-16);
                for(let h=1;h<=5;h++) {
                    const win=k<2 && h>1 && h+k<6;
                    put(x,base+h,2,win ? (h===5 ? starX : paneX) :
                        k===2 ? trim : masonry(x,base+h,2));
                    if(k===1 && h===5) put(x,base+h,1,'stone_brick_stairs[half=top,facing='+(x<16?'west':'east')+']');
                    if(k===2) put(x,base+h,1,h%4===1?carved:'stone_brick_wall[up=true]');
                }
                put(x,base,1,trim);
            }
            for(let x=7;x<=12;x++) {
                put(x,base,1,x===7||x===12?carved:oak);
                put(x,base-1,1,'dark_oak_stairs[half=top,facing=south]');
            }
            // A low writing bench runs below the sill. The light and the
            // seat are offset so that the view stays open in both directions.
            for(let x=14;x<=18;x++) put(x,base+1,3,x===14||x===18 ? oak : 'oak_slab[type=top]');
            put(14,base+2,3,'potted_azure_bluet');
            put(18,base+2,3,'flower_pot');
            put(16,base+1,5,'spruce_stairs[facing=south]');
            put(18,base+1,9,'lectern[facing=west]');
            for(let x=8;x<=13;x++) {
                put(x,base+1,12,oak);
                for(let y=2;y<=4;y++) put(x,base+y,12,x%4 ? 'bookshelf' : post);
            }
        }
    }
    for(let v=1;v<=3;v++) {
        for(let x=7;x<=17;x++) {
            const i=x-9, h=32+Math.max(0,Math.min(i,6)), up=i>0 && i<=6;
            put(x,h,v,up ? 'oak_stairs[facing=east]' : x===7 || x===17 ? trim:oak);
            if(up) put(x,h-1,v,'dark_oak_stairs[half=top,facing=west]');
            for(let y=h+1;y<=Math.min(42,h+4);y++) put(x,y,v,'air');
            if(!up && x>15) put(x,h-1,v,joist);
        }
    }
    for(let v=9;v<=11;v++) for(let x=8;x<=16;x++) {
        const i=15-x, h=38+Math.max(0,Math.min(i,6)), up=i>0 && i<=6;
        put(x,h,v,up?'oak_stairs[facing=west]':oak);
        if(up) put(x,h-1,v,'dark_oak_stairs[half=top,facing=east]');
        for(let y=h+1;y<=Math.min(48,h+4);y++) put(x,y,v,'air');
    }
    for(let h=33;h<=43;h++) put(7,h,1,h%6===3?carved:post);
    for(let x=7;x<=17;x++) {
        put(x,43,1,beam);
        if(x===12 || x===16) {
            put(x,42,1,'chain');
            put(x,41,1,'lantern[hanging=true]');
        }
    }
    for(let x=7;x<=9;x++) put(x,33,0,x!==8 ? carved:cap);
    put(7,34,0,'lantern');
    for(let x=16;x<=18;x++) put(x,38,0,x===17?oak:trim);
    put(17,39,0,'lantern');
    // A broken, asymmetrical slate roof: the bookstall projects two blocks
    // beyond its frame, the street end turns into a short hipped roof.
    for (let x=6;x<=19;x++) for (let v=1;v<=14;v++) {
        const start=x<9 ? 1 : x<14 ? 2 : 1;
        if (v<start) continue;
        const rise=Math.min(x-6,19-x,14-v,4);
        const h=50+rise;
        const facing=14-v===rise ? 'north' : x<=10 ? 'east' : 'west';
        for (let y=50;y<h;y++) {
            const end=v===start;
            put(x,y,v,end ? y===h-1 ? beam : 'spruce_planks' : 'dark_oak_planks');
        }
        const edge=v===start || x===6 || x===19;
        put(x,h,v,rise===4 ? edge ? trim : tile :
            (edge?'stone_brick':'deepslate_tile')+'_stairs[facing='+facing+']');
    }
    for (const x of [10,15]) {
        const v=x===10 ? 2 : 1;
        put(x,55,v,'gold_block');
        put(x,56,v,cap);
    }
    // A recessed attic light and a stepped slate eave over the open stall.
    for(let x=8;x<=13;x++) {
        const a=Math.abs(x-11);
        const top=54-Math.min(2,a);
        put(x,top,0,a===0?'deepslate_tiles':'deepslate_tile_stairs[facing='+(x<11?'east':'west')+']');
        for(let h=50;h<top;h++) put(x,h,1,x===11&&h>=51 ?
            (h===53 ? star : glass) : a===1 ? post : 'spruce_planks');
        put(x,50,0,beam);
        put(x,top,1,x===11?trim:'stone_brick_stairs[facing='+(x<11?'east':'west')+']');
        if(a===1) put(x,49,0,'dark_oak_stairs[half=top,facing=south]');
    }
    for(let h=51;h<=53;h++) for(let v=2;v<=4;v++) put(11,h,v,'air');
    put(11,55,0,cap);
    for(let v=0;v<=2;v++) put(8,49,v,joist);
    put(8,48,0,'chain');
    put(8,47,0,gilded);
    for (let y=52;y<=55;y++) put(16,y,11,y===55 ? carved : brick);
    put(16,56,11,cap);
    // Vines follow the recessed jambs and trail down the stepped foundation.
    for (const [x,v,y,n] of [[7,3,36,4],[17,3,37,2],[7,0,30,4],[6,4,25,6],[6,10,25,8]]) {
        for (let k=0;k<n;k++) {
            if (x===6) {
                if (read(7,y-k,v)!=='air') put(6,y-k,v,k===0 ? leaves : 'vine[east=true]');
            } else if (read(x,y-k,v+1)!=='air') {
                put(x,y-k,v,k===0 ? leaves : 'vine[south=true]');
            }
        }
    }
};
