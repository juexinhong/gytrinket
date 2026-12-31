'use strict';
const {star:starGlass} = require('./glazing');

module.exports = function halls({put,masonry,facade,step,drop,brick,trim,carved,gold,
    pale,lamp,opal,stoneWall},floors,radii) {
    const {min,abs,max}=Math;
    // The inner arcade carries the vault outside the 17 x 17 stair core.
    // Place one bay at a time so the diagonal faces stay free for windows.
    const dark='polished_deepslate', edge='yellow_stained_glass', brass='raw_gold_block';
    const wood='dark_oak_planks', cornice='dark_oak_slab[type=top]';
    function arcade(i,depth,span,base,top) {
        const wall=facade(i);
        for (const sign of [-1,1]) {
            for(let d=depth-1;d<=depth+1;d++) {
                const s=span*sign;
                for(let y=base+1;y<top;y++) {
                    const v=min(top-y,y-base);
                    const id=v===1 || v===4 ? carved : v===2 || v===3 ?
                        trim : d===depth ? masonry(s,y,d) : pale;
                    wall(s,d,y,id);
                    if(d===depth) {
                        wall(s+sign,d,y,v===2 || v===5 ? carved : v<4 ? trim : stoneWall);
                        wall(s-sign,d,y,v<3 ? trim : y===top-5 ? lamp : y===base+5 ? gold : v===4 ? carved : pale);
                    }
                }
                for(let j=1;j<span;j++) {
                    const h=top-3-j;
                    for(let y=h;y<top;y++) {
                        const border=y===h+1 || y===h+3;
                        wall(j*sign,d,y,y===h ? step(i+(sign>0?1:3),'top') :
                            border ? pale : d===depth ? trim : masonry(j,y,d));
                    }
                }
                for(let k=1;k<4;k++) {
                    const h=top-4-k;
                    wall(sign*(span+k),d,h,step(i+(sign>0?3:1),'top'));
                    for(let y=h+1;y<top;y++) wall(sign*(span+k),d,y,y===h+1?trim:brick);
                }
            }
            wall(sign*span,depth-2,base+2,step(i,'top'));
            wall(sign*span,depth-2,base+3,'lantern');
            wall(sign*span,depth+2,base+8,step(i+2,'top'));
            wall(sign*span,depth+2,base+9,'lantern');
        }
        for(let d=depth-1;d<=depth+1;d++) {
            wall(0,d,top-3,carved);
            wall(0,d,top-2,gold);
            wall(0,d,top-1,trim);
        }
        drop(wall,0,depth,top-3,2);
    }
    // Freestanding book stacks, low reading desks and the remnants of the
    // old apothecary. All furnishings use blocks without ticking entities.
    function study(i,sign,base,depth,n,kind) {
        const wall=facade(i);
        const shelf=kind===1 ? 6 : kind===3 ? 4 : 8;
        const dir=i+(sign>0 ? 1:3);
        for(let k=0;k<n;k++) {
            const d=depth+k;
            const pillar=!k || k===n-1 || k%5===0;
            const broken=kind===3 && k>2;
            const peak=broken ? max(2,shelf-(k%4)) : shelf;
            for(let h=1;h<=peak;h++) {
                const id=pillar?'stripped_dark_oak_log' : h===1 || h===peak ? wood :
                    kind===2 && h%3===0 ? (k%3===0?starGlass:edge) : 'bookshelf';
                wall(sign*8,d,base+h,id);
                if(pillar && h<peak && h>2) wall(sign*7,d,base+h,'dark_oak_fence');
            }
            wall(sign*8,d,base+peak+1,k===1 ? 'lantern' : 'dark_oak_slab');
            if(!broken) wall(sign*7,d,base+peak,cornice);
            if(pillar && !broken) {
                wall(sign*7,d,base+2,step(dir,'top','dark_oak'));
                wall(sign*7,d,base+3,'lantern');
            }
            if(k>0 && k<n-1 && k%5) {
                wall(sign*5,d,base+1,step(dir,'top',kind===2?'stone_brick':'spruce'));
                if(k%5===1) wall(sign*5,d,base+2,'lantern');
                if(k%5===2) wall(sign*5,d,base+2,'red_carpet');
                if(k%5===3) wall(sign*3,d,base+1,step(dir+2,'bottom','dark_oak'));
            }
        }
    }
    function chamber(level,base,top,r) {
        const end=r-4;
        for(let i=0;i<4;i++) {
            const wall=facade(i);
            // Geometric pavements create a broad nave on the entrance level,
            // then split into smaller side aisles as the masonry steps in.
            const balconyStair=level===1 && i%2===1;
            for(let s=-6;s<=6;s++) for(let d=9;d<=end;d++) {
                if(balconyStair && d>18) continue;
                const t=abs(s), k=(d-9)%10, star=t+min(k,10-k);
                const id=t===6 ? pale : t===5 ? (k===3 ? gold:trim) :
                    t===3 || star===3 ? (k===3?brass:gold) :
                    star===0 ? lamp : star===1 ? brass : star===2 ? carved : t<3 ? dark : brick;
                wall(s,d,base,id);
            }
            // Pull the entry arch two blocks out, leaving a three-wide turn
            // from the north aisle to the foot of the first flight.
            const entry=level===0 && i===0;
            arcade(i,entry ? 14 : 12,7,base,top);
            if(entry) {
                for(let k=2;k<=7;k++) {
                    wall(-k,10,base,k===7 ? lamp : gold);
                    wall(-k,11,base,k===7 ? carved : trim);
                    wall(-k,9,base,k===7 ? gold : trim);
                }
            }
            if(r>=32 && !balconyStair) arcade(i,26,7,base,top);
            const limit=min(r-5,r>=32 ? 23 : 24);
            if(!balconyStair && limit>=19) {
                for(const sign of [-1,1]) study(i,sign,base,16,limit-15,
                    level===0 ? 0 : (level+i+sign+4)%4);
            }
            // Square lanterns at the four cardinal points mark the way out.
            const c=balconyStair ? 16 : r>=30 ? 21 : r-6;
            for(let h=top-1;h>top-6;h--) wall(0,c,h,'chain');
            for(let d=c-1;d<=c+1;d++) for(let s=-1;s<=1;s++) {
                const corner=d!==c && s!==0;
                for(let k=0;k<5;k++) {
                    const cap=k===0 || k===4;
                    const id=cap ? corner?trim:gold : corner?dark : k===2 ? lamp:edge;
                    wall(s,d,top-6-k,id);
                }
            }
            wall(0,c,top-11,'lantern[hanging=true]');
            // A keystone in each diagonal vault throws light across the books.
            const p=Math.floor(r*.58);
            for(let h=1;h<6;h++) wall(p,p,top-h,'chain');
            wall(p,p,top-6,carved);
            wall(p,p,top-7,opal);
            wall(p,p,top-8,edge);
            wall(p,p,top-9,'lantern[hanging=true]');
        }
    }

    // Two quarter-turn flights join each pair of floors. Each landing is 3x3,
    // with a four-block head clearance up to the observatory terrace.
    for(let floor=0;floor<radii.length;floor++) {
        const base=floors[floor],top=floors[floor+1];
        chamber(floor,base,top,radii[floor]);
        const rise=(top-base)/2;
        for(const x of [-5,5]) for(const z of [-5,5]) {
            for(let y=base+1;y<top;y++) {
                const d=min(y-base,top-y);
                put(x,y,z,d===1 ? carved : d===2 ? trim : masonry(x,y,z));
            }
        }
        for(let leg=0;leg<2;leg++) {
            const side=(floor*2+leg)%4, wall=facade(side);
            const start=base+leg*rise;
            for(let d=6;d<=8;d++) {
                for(let s=-5;s<=5;s++) {
                    const n=s+6, stepY=start+min(n,rise);
                    wall(s,d,stepY-1,masonry(s,stepY,d));
                    wall(s,d,stepY,n<=rise ? step(side+1) : trim);
                    for(let j=1;j<=4;j++) wall(s,d,stepY+j,'air');
                }
                for(let s=6;s<=8;s++) {
                    wall(s,d,start+rise-1,trim);
                    wall(s,d,start+rise,carved);
                    for(let j=1;j<=4;j++) wall(s,d,start+rise+j,'air');
                }
            }
            for(let s=-5;s<=5;s++) {
                const y=start+min(s+6,rise);
                wall(s,5,y-1,brick);
                wall(s,5,y,trim);
                wall(s,5,y+1,s===0 ? 'lantern' : stoneWall);
            }
            wall(5,5,start+rise,trim);
        }
        // The gold and amber inlay is centred on the open stairwell.
        const materials=[starGlass,'yellow_stained_glass',carved,trim,'polished_deepslate',trim];
        for(let x=-4;x<=4;x++) for(let z=-4;z<=4;z++) {
            const d=abs(x)+abs(z);
            if(d<=5) put(x,base,z,materials[d]);
        }
        // A suspended brass compass repeats the paving motif over the hall.
        // The four suspension points stay inside the stairwell's clear span.
        const ring=top-6;
        for(let i=0;i<4;i++) {
            const wall=facade(i);
            for(let h=ring+1;h<top;h++) wall(0,3,h,'chain');
            for(let s=-1;s<=1;s++) {
                wall(s,3,ring,s===0 ? gold : 'polished_deepslate_slab[type=top]');
                wall(s,2,ring,s===0 ? trim : 'polished_deepslate_slab[type=top]');
            }
            wall(2,2,ring,'polished_deepslate_slab[type=top]');
            wall(0,1,ring,gold);
            drop(wall,0,3,ring,1);
        }
        put(0,ring,0,lamp);
        put(0,ring-1,0,'yellow_stained_glass');
    }
    // Inlaid compass on the open roof. Keep the arrival landing unobstructed.
    for(let i=0;i<4;i++) {
        const wall=facade(i);
        for(let d=1;d<=5;d++) {
            wall(0,d,172,d===5 ? lamp : d===4 ? carved : 'gold_block');
            for(const h of [-1,1]) {
                wall(h,d,172,d<3 ? trim : 'polished_deepslate');
                if(d>1 && d<5) wall(h*d,d,172,d===4 ? carved : 'polished_deepslate');
            }
        }
    }
    put(0,172,0,'gilded_blackstone');

};
