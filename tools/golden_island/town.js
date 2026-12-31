'use strict';

const {glass, star, pane} = require('./glazing');
const compass = ['north', 'east', 'south', 'west'];
const brick = 'stone_bricks', trim = 'polished_andesite', carved = 'chiseled_stone_bricks';
const slab = 'smooth_stone_slab', gold = 'gold_block', tile = 'deepslate_tiles';

module.exports = function buildTown({set, get}, lots) {
    for (const lot of lots) house(set, get, lot);
};

// Local front is north. Reserve the outermost row for cornices and buttresses.
function house(set, get, {x, z, y, w, d, front, seed, floors, ruin, kind}) {
    const turn = compass.indexOf(front);
    const W = turn % 2 ? d : w, D = turn % 2 ? w : d;
    const C = (W - 1) / 2, B = (D - 1) / 2, eaves = floors * 6;
    const terrace = seed%5===4;
    const dir = i => compass[(turn + i) % 4];
    const X = (u, v) => x + [u, w - 1 - v, w - 1 - u, v][turn];
    const Z = (u, v) => z + [v, u, d - 1 - v, d - 1 - u][turn];
    const put = (u, h, v, id) => set(X(u,v), y+h, Z(u,v), id);
    const read = (u,h,v) => get(X(u,v), y+h, Z(u,v));
    const stair = (name, side, upside = false) =>
        name + '_stairs[facing=' + dir(side) + (upside ? ',half=top]' : ']');
    const beam = 'stripped_dark_oak_log[axis=' + (turn%2 ? 'z' : 'x') + ']';
    const rafter = 'stripped_dark_oak_log[axis=' + (turn%2 ? 'x' : 'z') + ']';
    function stone(u,h,v) {
        let n = Math.imul(u + seed, 73856093) ^ Math.imul(h, 19349663) ^ Math.imul(v, 83492791);
        n = (n >>> 0) % 64;
        return n < 7 ? 'cracked_stone_bricks' : n < 11 ? 'andesite'
            : n < 14 && (ruin || h < 5) ? 'mossy_stone_bricks' : brick;
    }

    const style = kind || ['academy','manor','terrace','guild'][seed%4];
    if (W>=15 && D>=15 && floors>=2 && style!=='cottage') {
        grandHouse({kind:style,W,D,C,B,eaves,seed,ruin,put,read,stone,stair,dir,beam,rafter});
        return;
    }

    // Broad timber floors have a stone rim and a projecting pale lip.
    for (let h = 0; h <= eaves; h += 6) {
        for (let u=0; u<W; u++) for (let v=0; v<D; v++) {
            const edge = Math.min(u,v,W-1-u,D-1-v);
            if (!edge && h && (u === 0 || u === W-1) && (v === 0 || v === D-1)) continue;
            put(u,h,v, !edge ? (h ? slab+'[type=top]' : trim)
                : edge === 1 || !h ? stone(u,h,v) : 'spruce_planks');
        }
    }

    for (let side=0; side<4; side++) {
        const n = side%2 ? D : W, mid = (n-1)/2;
        function wall(i,h,j,id) {
            if (side===0) put(i,h,j,id);
            if (side===1) put(W-1-j,h,i,id);
            if (side===2) put(W-1-i,h,D-1-j,id);
            if (side===3) put(j,h,D-1-i,id);
        }
        const inward = (side+2)%4;
        const grille = 'iron_bars[' + dir((side+1)%4) + '=true,' + dir((side+3)%4) + '=true]';
        for (let a=0; a<eaves; a+=6) {
            const cut = ruin && !side && (a===0 || a===6 || seed%3);
            const gate = !side && !a;
            for (let i=1; i<n-1; i++) {
                const offset = Math.abs(i-mid);
                for (let k=1; k<=5; k++) wall(i,a+k,1,stone(i,a+k,side));
                const torn = cut && i>1 && i<n-2 && (W<13 || i<n-4 || (seed+a)%4===0);
                if (torn) {
                    for (let k=1; k<=4; k++) wall(i,a+k,1,'air');
                    wall(i,a+5,1,beam);
                    if (i===2 || i===n-3) wall(i,a+4,1,stair('dark_oak',i===2?3:1,true));
                    if (i===mid+1) wall(i,a+4,1,'lantern[hanging=true]');
                    if (W>=13 && i===mid+2) {
                        for (let k=1;k<=4;k++) wall(i,a+k,1,'stripped_dark_oak_log');
                    }
                    if (a && i===2) wall(i,a+1,0,'lantern');
                    continue;
                }
                if (gate && offset <= 1) {
                    for (let k=1; k<=(offset?3:4); k++) wall(i,k,1,'air');
                    if (offset) wall(i,4,1,stair('stone_brick',i<mid?3:1,true));
                    else wall(i,5,1,carved);
                    continue;
                }
                const pier = i===1 || i===n-2 || (n>=13 && offset===2);
                if (pier) {
                    for (let k=1; k<=5; k++) wall(i,a+k,0,k===1 ? trim : k===5 ? carved : stone(i,k,side+7));
                } else if (offset===mid-2 || (!gate && !offset) || (n>=15 && offset===3)) {
                    wall(i,a+1,0,stair('polished_andesite',inward,true));
                    for (let k=2; k<=4; k++) {
                        wall(i,a+k,1,pane(dir(side),k===4 && !offset));
                        if (!a && (seed+side)%3===0) wall(i,a+k,0,grille);
                    }
                    wall(i,a+5,0,stair('stone_brick',inward));
                } else if ((seed + side + i + a) % 5 === 0) {
                    for (let k=5; k>=2; k--) wall(i,a+k,0,'vine['+dir(inward)+'=true]');
                }
            }
            // Twin lancets in the stepped arch over the guild entrance.
            if (a===6 && !side && !cut && W>=11 && seed%3!==1) {
                for(let i=-1;i<=1;i++) for(let k=1;k<=5;k++) {
                    const edge=k===1||k===5;
                    wall(mid+i,a+k,0,edge ? i?trim:carved : i?'air':'stone_brick_wall[up=true]');
                    wall(mid+i,a+k,1,edge || !i ? brick : pane(dir(side),k===4));
                }
            }
        }
    }
    for (let a=0; a<eaves; a+=6) {
        // Furnish the opposite side to leave a clear path down the middle.
        for (let v=3; v<D-3; v++) {
            if (v===B+1) continue;
            for (let k=1; k<=3; k++) put(W-3,a+k,v,k===1 ? 'spruce_planks' : 'bookshelf');
            put(W-3,a+4,v,'dark_oak_slab');
        }
        put(W-3,a+1,B+1,'stripped_spruce_log');
        put(W-3,a+2,B+1,'lantern');
        if (D>=11) {
            for (let u=2; u<W-2; u++) {
                put(u,a+1,D-3, u===C ? 'crafting_table' : 'spruce_planks');
                if (u!==C) for (let k=2; k<=3; k++) put(u,a+k,D-3,'bookshelf');
            }
            put(C,a+2,D-3,'lantern');
        }
        if (W>=11) {
            put(C+1,a+1,3,'spruce_fence');
            put(C+1,a+2,3,'brown_carpet');
            put(C+1,a+1,4,stair('spruce',2));
        }
        const stairs = a+6<eaves || terrace;
        if (W>9 || B>6 || !stairs) {
            put(C,a+5,B,'chain');
            put(C,a+4,B,'lantern[hanging=true]');
        }
        if (W>=13 && D>=11) for (let i=C; i<=C+1; i++) for (let j=5; j<=D-5; j++) {
            if (read(i,a+1,j)==='air') put(i,a+1,j, j===B ? 'yellow_carpet' : 'blue_carpet');
        }
        if (stairs) switchback(put,stair,a);
    }

    // Surviving watch terraces break the roofline. Their last flight opens
    // directly to the sky, with the parapet set outside the stairwell.
    if (terrace) {
        for (let u=1; u<W-1; u++) for (let v=1; v<D-1; v++) {
            const a = Math.min(u-1,W-2-u), b = Math.min(v-1,D-2-v);
            if (a && b) continue;
            const t = a+b;
            if (ruin && v===1 && t>1) continue;
            put(u,eaves+1,v,t%2===0 ? brick : 'stone_brick_slab');
            if (!t) {
                put(u,eaves+2,v,carved);
                put(u,eaves+3,v,seed%2 ? gold : trim);
                put(u,eaves+4,v,seed%2 ? 'lightning_rod' : 'lantern');
            } else if (t%4===0) put(u,eaves+2,v,'lantern');
        }
        return;
    }

    // Turn some ridges across the street, run pale gable steps up both ends.
    const across = seed%5===1 || seed%5===3;
    const span = across ? D : W, len = across ? W : D, ridge=(span-1)/2;
    // A shallow, capped ridge on the riverfront cottage leaves a gap
    // between the broken library and the foreground roofs.
    const crown = style==='cottage' && across ? ridge-2 : ridge;
    function roof(i,h,j,id) {
        if (across) put(j,eaves+h,i,id);
        else put(i,eaves+h,j,id);
    }
    for (let i=0; i<span; i++) {
        const rise = Math.min(i,span-1-i,crown);
        const slope = (across ? 2 : 1) + (i>ridge ? 2 : 0);
        for (let j=0; j<len; j++) {
            const edge = Math.min(j,len-1-j);
            if (edge===1) for (let k=1;k<=rise;k++) {
                roof(i,k,j, i===ridge && k<=3 ? (k===2?star:carved) : stone(i,k,j));
            }
            if (ruin && j>1 && j<len-2 && i>=2 && i<=ridge && Math.abs(j-3)+Math.abs(i-3)<2+seed%2) {
                if (j===3) roof(i,rise,j,across ? rafter : beam);
                continue;
            }
            roof(i,1+rise,j, rise===crown ? (edge ? tile : trim)
                : stair(edge ? 'deepslate_tile' : 'stone_brick',slope));
        }
    }
    for (const j of [0,len-1]) {
        roof(ridge,crown+2,j,gold);
        roof(ridge,crown+3,j,'lightning_rod');
        for (const i of [1,span-2]) {
            roof(i,2,j,carved);
            roof(i,3,j,seed%2 ? 'lantern' : slab);
        }
    }
    // On long roofs a small projecting gable interrupts the dark slope.
    if (len>=13 && span>=11 && crown>=5 && (!ruin || across)) {
        const middle = (len-1)/2;
        const along = across ? 1 : 2;
        for (let dj=-2;dj<=2;dj++) {
            const j = middle+dj, cap = 6-Math.abs(dj);
            for (let i=0;i<cap;i++) {
                if (i>0) for (let k=i+1;k<cap;k++) {
                    roof(i,k,j,i===1 && !dj && (k===3 || k===4) ? glass : stone(i,k,j));
                }
                roof(i,cap,j,dj ? stair(i ? 'deepslate_tile' : 'stone_brick',dj<0 ? along : along+2)
                    : i ? tile : trim);
            }
        }
        roof(0,2,middle,trim);
        roof(0,3,middle,'iron_bars');
        roof(0,4,middle,'iron_bars');
        roof(0,5,middle,carved);
        roof(0,7,middle,'lantern');
    }
    if (seed%3===2) {
        const h = ridge + 3;
        for (let k=0; k<=h; k++) put(W-3, eaves+k, D-3, k===h ? carved : 'stone_bricks');
        put(W-3,eaves+h+1,D-3,'polished_andesite_slab');
    }
}

function switchback(put,stair,base) {
    // Two three-step flights share a landing even on a 9x9 plot.
    for (let t=0; t<3; t++) {
        put(2,base+1+t,3+t,stair('spruce',2));
        if (t) put(2,base+t,3+t,stair('dark_oak',0,true));
        put(2+t,base+3,6,'spruce_planks');
        put(2+t,base+6,6,'air');
        put(4,base+4+t,5-t,stair('spruce',0));
        put(4,base+3+t,5-t,stair('dark_oak',2,true));
        if (t<2) put(4,base+6,5-t,'air');
    }
    for (let k=1; k<=3; k++) put(3,base+k,5,'stripped_spruce_log');
    put(3,base+4,5,'spruce_fence');
}

// A stepped footprint defines each occupied storey. Exterior runs become
// arched stone galleries, recessed windows or broken timber bays. All four
// plans keep the same north-west stair, including on projecting terraces.
function grandHouse({kind,W,D,C,B,eaves,seed,ruin,put,read,stone,stair,dir,beam,rafter}) {
    const {min,max,abs,floor,round} = Math;
    const school = kind==='academy', manor = kind==='manor';
    const terrace = kind==='terrace', guild = kind==='guild';
    const wing = W>=23 ? 8 : 6;
    const radius = W>=21 ? 4 : W>=17 ? 3 : 2;
    const bellX = W-2-radius, bellZ = 1+radius;
    const west = bellX-radius;
    const leaves = 'azalea_leaves[persistent=true]';
    const dirs = [[0,-1],[1,0],[0,1],[-1,0]];
    const half = 'smooth_stone_slab[type=top]';
    const levels = eaves/6;
    const lowerWing = max(6,eaves-6*(1+(seed>>2)%2));
    const openHall = school || guild;

    function inside(u,v,f) {
        if (f<0 || f>=levels || u<1 || v<1 || u>W-2 || v>D-2) return false;
        if (u<=6 && v<=8) return true;
        if (manor) {
            if (u<=wing) return v<=D-3;
            if (u>=W-wing-1) return f*6<lowerWing && v>1 && v<=D-4;
            return v>=4;
        }
        if (terrace) {
            const tier = min(3,f);
            return u<=W-2-tier && v>=1+min(2*tier,B-3) && v<=D-2-tier &&
                u+v<=W+D-5-3*tier;
        }
        if (guild) return u<west || v<=bellZ+radius || v<=D-4;
        // The vaulted front and side ranges surround an open, planted court.
        return W<19 || D<17 || u<=6 || u>=W-7 || v<=6 || v>=D-6;
    }

    function finial(u,h,v,tall) {
        put(u,h,v,carved);
        put(u,h+1,v,tall ? gold : trim);
        put(u,h+2,v,tall ? 'lightning_rod' : 'lantern');
    }
    function ivy(u,h,v,inward,length) {
        if (u<0 || v<0 || u>=W || v>=D) return;
        const [dx,dz]=dirs[inward];
        for (let k=0;k<length && h-k>=1;k++) {
            if (read(u,h-k,v)!=='air') break;
            if (k===0 || k===1 && length>4) put(u,h-k,v,leaves);
            else if (read(u+dx,h-k,v+dz)!=='air') put(u,h-k,v,'vine['+dir(inward)+'=true]');
        }
    }
    // Hipped courses and a broad ridge, with a diagonal break through
    // selected sections so that the surviving rafters can be seen below.
    function roof(x0,x1,v0,v1,h,rise,broken=false) {
        for (let u=x0;u<=x1;u++) for (let v=v0;v<=v1;v++) {
            const distances=[v-v0,x1-u,v1-v,u-x0];
            const d=min(...distances), facing=(distances.indexOf(d)+2)%4;
            const y=h+1+min(rise,d);
            if (broken && u>x0+1 && u>=x1-3 && v<=v0+1+(u+seed)%3) {
                if ((u+seed)%2===0) put(u,y-1,v,rafter);
                continue;
            }
            if (d>0) put(u,y-1,v,d===1 ? tile : 'dark_oak_planks');
            put(u,y,v,d>=rise ? tile : stair(d ? 'deepslate_tile':'stone_brick',facing));
            if (d>=rise && (u===x0+rise || u===x1-rise)) put(u,y+1,v,'deepslate_tile_slab');
        }
    }

    // Draw one exposed run. Tangent coordinates increase towards +u or +v,
    // irrespective of which side of the street the house is facing.
    function facade(f,side,offset,lo,hi) {
        const [dx,dz]=dirs[side], horizontal=dz!==0;
        const inward=(side+2)%4;
        const along=horizontal ? 1 : 2;
        const front=side===0 && offset<=4 && lo<=C && hi>=C;
        const tall = openHall && (side===0 || school && side!==2) && f<2;
        const h=tall?0:6*f;
        const H=tall?12:6;
        if(tall && f===1) return;
        const arcade = school || terrace && f>0;
        const length=hi-lo;
        let bays=max(1,round(length/(tall ? 6 : 5)));
        if(front && bays%2===0) bays--;
        const bay = length/bays;
        const grille='iron_bars['+dir(along)+'=true,'+dir(along+2)+'=true]';
        const middle=round((lo+hi)/2);
        for(let i=lo;i<=hi;i++) {
            const u=horizontal?i:offset, v=horizontal?offset:i;
            const wall=(k,d,id)=>put(u+d*dx,h+k,v+d*dz,id);
            const b=bay ? min(bays-1,floor((i-lo)/bay)) : 0;
            const a=lo+round(b*bay), c=lo+round((b+1)*bay);
            const dist=min(i-a,c-i), mid=round((a+c)/2);
            const gate=front && f===0 && abs(i-C)<=1;
            const arch=front && abs(i-C)<=(guild ? 3 : 2);
            const broken=ruin && length>=9 && side===0 && i>middle+1 && i<hi-1 && !arch;
            const pier=(!dist || i===lo || i===hi) && !arch;
            const open=gate || broken || arcade && !pier || guild && arch && tall;
            const window=!open && !pier && (i===mid || c-a>6 && i===mid-1);
            const cut=H-2-max(0,3-dist);
            const height=arch ? H-2-abs(i-C) : cut;
            // Double-height arcades omit the middle floor at the outer edge.
            for (let k=1;k<H;k++) {
                if (broken && k<H-1) continue;
                if (open && k<=height) continue;
                let id=stone(u,h+k,v);
                if (broken) id=horizontal?beam:rafter;
                else if (open && k===height+1 && k<H-1) id=stair('stone_brick',i<mid ? along+2:along,true);
                else if (window && k>=2 && k<=H-2) {
                    id=tall ? (k===H-2 ? star : glass) : pane(dir(side),k===H-2);
                    if (tall && k<=3) wall(k,1,grille);
                }
                wall(k,0,id);
            }
            if (pier) {
                for (let k=1;k<H;k++) wall(k,1,k===1||k===H-1 ? carved :
                    k===2 || k===H-2 ? trim : stone(u+5,h+k,v));
                wall(H,1,trim);
                if (h+H===eaves && (i===hi || i===lo) && !manor && !guild)
                    finial(u+dx,h+H+1,v+dz,false);
            } else if (window) {
                wall(1,1,stair('polished_andesite',inward,true));
                wall(H-1,1,stair('stone_brick',inward));
            } else if (open && !broken && dist===1 && !gate) {
                wall(height+1,1,stair('polished_andesite',i<mid ? along+2:along,true));
                for (let k=height+2;k<H;k++) wall(k,1,trim);
            } else if (!open && (seed+h+i+side)%4===0) {
                ivy(u+dx,h+H-1,v+dz,inward,H-2);
            }
            if (!broken && !pier) wall(H,1,half);
            if (broken && i===hi-2) {
                for (let k=1;k<H;k++) wall(k,0,'stripped_spruce_log');
                wall(H-2,1,'oak_trapdoor[open=true,facing='+dir(side)+']');
            }
        }
    }

    // Stone and wood floors. The atrium remains open all the way down.
    for (let u=0;u<W;u++) for(let v=0;v<D;v++) put(u,0,v,stone(u,0,v));
    for(let f=0;f<levels;f++) {
        const top=(f+1)*6;
        for(let u=1;u<W-1;u++) for(let v=1;v<D-1;v++) {
            if (!inside(u,v,f)) continue;
            const edge=dirs.some(([dx,dz])=>!inside(u+dx,v+dz,f));
            const high=f===0 && openHall && (v===1 || u>5 && v<=3 ||
                school && (u===1 || u===W-2 || u===W-3 || u===2 && v>=8));
            if (!high) put(u,top,v,edge ? trim : top===eaves ? stone(u,top,v) : 'spruce_planks');
            if (edge && !inside(u,v,f+1) && (terrace || manor && top<eaves)) {
                const post=(u+v+seed)%5===0;
                put(u,top+1,v,post ? carved : 'stone_brick_slab');
                if (post) put(u,top+2,v,'lantern');
            }
        }
    }
    // Segment walls at each change of depth. Projecting wings, courts and
    // inset galleries all receive their own real openings and end pillars.
    for(let f=0;f<levels;f++) for(let side=0;side<4;side++) {
        const [dx,dz]=dirs[side], horizontal=dz!==0;
        const N=horizontal?W:D, M=horizontal?D:W;
        for (let j=1;j<M-1;j++) {
            let start=-1;
            for(let i=1;i<N;i++) {
                const u=horizontal?i:j, v=horizontal?j:i;
                if (inside(u,v,f) && !inside(u+dx,v+dz,f)) {
                    if (start<0) start=i;
                } else if (start>=0) {
                    facade(f,side,j,start,i-1);
                    start=-1;
                }
            }
        }
    }

    // Place an inner range behind the deep front loggia, with amber lancets
    // separated by narrow masonry ribs. A breach exposes the stacks.
    for (let f=0;f<levels;f++) {
        const h=6*f;
        if (openHall) {
            for (let u=6;u<W-3;u++) {
                if (abs(u-C)<=1 || ruin && u>C+2) continue;
                for (let k=1;k<6;k++) {
                    const light=(u+seed)%3===0 && k>=2 && k<=4;
                    put(u,h+k,5,light ? pane(dir(0)) : stone(u,h+k,5));
                }
            }
            for (const u of [C-2,C+2]) {
                const v=f===0 ? 4 : 3;
                if (read(u,h+6,v)==='air') continue;
                put(u,h+5,v,'chain');
                put(u,h+4,v,'lantern[hanging=true]');
            }
        }
        // Vary shelves, writing desks and draped passages by floor.
        for (let u=6;u<W-3;u++) {
            for (let v=D-3;v>=7;v--) {
                if (!inside(u,v+1,f) || !inside(u+1,v,f) || read(u,h+1,v)!=='air') continue;
                put(u,h+1,v,'spruce_planks');
                if ((u+f+seed)%4) {
                    put(u,h+2,v,'bookshelf');
                    put(u,h+3,v,'bookshelf');
                    put(u,h+4,v,'oak_slab');
                } else put(u,h+2,v,'lantern');
                break;
            }
        }
        if (inside(C+3,6,f) && read(C+3,h+1,6)==='air') {
            put(C+3,h+1,6,'oak_planks');
            put(C+3,h+2,6,'lantern');
        }
        if (ruin && inside(W-4,5,f)) {
            for (let u=W-6;u<=W-4;u++) {
                put(u,h+1,5,'stripped_spruce_log');
                for(let k=2;k<=4;k++) put(u,h+k,5,'bookshelf');
            }
            put(W-4,h+1,4,'oak_slab[type=top]');
            put(W-4,h+2,4,'lantern');
        }
        for (let u=6;u<W-3;u+=5) {
            if (inside(u,B,f) && read(u,h+6,B)!=='air' && read(u,h+4,B)==='air') {
                put(u,h+5,B,'chain');
                put(u,h+4,B,'lantern[hanging=true]');
            }
        }
    }
    if (school) {
        const court = W>=19 && D>=17;
        roof(1,W-2,1,6,eaves,2,ruin);
        roof(1,W-2,D-6,D-2,eaves,2,false);
        roof(1,6,6,D-6,eaves,2,false);
        roof(W-7,W-2,6,D-6,eaves,2,ruin);
        if (!court) roof(6,W-7,6,D-6,eaves,1);
        for (const u of [2,W-3]) {
            for (let k=1;k<=3;k++) put(u,eaves+k,2,trim);
            for (let i=-1;i<=1;i++) for (let j=1;j<=4;j++)
                put(u+i,eaves+4,j,(i===0 || j===1 || j===4) ? carved : trim);
            finial(u,eaves+5,2,true);
        }
        if (court) {
            for (let u=7;u<=W-8;u++) for (let v=7;v<=D-7;v++) {
                const border = u===7 || u===W-8 || v===7 || v===D-7;
                if (border && u!==C && (u+v+seed)%3) put(u,1,v,leaves);
                else put(u,0,v,(u+v)%3 ? trim : 'mossy_stone_bricks');
            }
        }
    } else if (manor) {
        // Three independent ridges leave the lower wing and its broken
        // purlins visible from the street and the neighbouring roofs.
        roof(0,wing+1,0,D-2,eaves,4,ruin);
        roof(wing+1,W-wing-2,3,D-1,eaves,3,ruin);
        roof(W-wing-2,W-1,1,D-3,lowerWing,3,true);
        for (let i=0;i<2;i++) {
            const high=eaves+4+(seed+i)%3;
            for (let h=eaves+1;h<=high;h++) put(3+i,h,D-5,h===high?trim:brick);
            put(3+i,high+1,D-5,'stone_brick_slab');
        }
        finial(round(wing/2),eaves+5,4,true);
        // Long timber balcony over the recessed entrance.
        for (let u=wing;u<=W-wing-1;u++) {
            put(u,6,2,beam);
            put(u,6,3,'spruce_planks');
            put(u,7,2,u===wing || u===W-wing-1 ? carved :
                'spruce_fence['+dir(1)+'=true,'+dir(3)+'=true]');
        }
    } else if (terrace) {
        const tier=min(3,levels-1);
        const front=1+min(tier*2,B-3);
        roof(1,6,1,8,eaves,2,false);
        roof(2,W-2-tier,front,D-3-tier,eaves,2,ruin);
        for (const u of [2,5]) finial(u,eaves+4,3,u===5);
        for(let f=1;f<levels;f++) {
            const v=1+min(min(3,f-1)*2,B-3);
            for(let u=7;u<=W-4-min(3,f);u+=4) {
                if (inside(u,v,f)) continue;
                put(u,f*6+1,v,carved);
                put(u,f*6+2,v,'lantern');
                for (let t=1;t<=2;t++) if (read(u+t,f*6+1,v)!==carved)
                    put(u+t,f*6+1,v,leaves);
            }
        }
    } else {
        // A heavy entrance arch, broken ribs and a detached-looking belfry
        // over the eastern corner. Its bronze bell hangs in an open lantern.
        roof(0,west,0,D-1,eaves,3,ruin);
        roof(west,W-1,bellZ+radius,D-4,eaves,2);
        const r=radius;
        const H=eaves+8;
        for (let i=-r;i<=r;i++) for (let j=-r;j<=r;j++) {
            const u=bellX+i,v=bellZ+j;
            const a=max(abs(i),abs(j)), b=min(abs(i),abs(j));
            if (a===r) {
                for (let h=1;h<=H;h++) {
                    if (h>eaves && b<r-1 && h-eaves<7-b) {
                        put(u,h,v,'air');
                        continue;
                    }
                    const corner=b===r;
                    const light=!b && h%6>=2 && h%6<=4;
                    put(u,h,v,h%6===0 ? trim : corner ? carved :
                        light ? h%6===4 ? star : glass : stone(u,h,v));
                }
            }
            put(u,eaves,v,trim);
            put(u,H,v,a===r ? trim : 'dark_oak_planks');
            if (a===r && b===r) finial(u,H+1,v,true);
            if (a<=1) put(u,H-4,v,a===1 ? 'cut_copper' : gold);
        }
        for (let j=1;j<=3;j++) put(bellX,H-j,bellZ,j===3 ? gold : 'chain');
        put(bellX,H-5,bellZ,'lantern[hanging=true]');
        roof(bellX-r,bellX+r,bellZ-r,bellZ+r,H,r);
        finial(bellX,H+r+2,bellZ,true);
        // An inlaid gold lozenge faces the principal street.
        for (let i=-2;i<=2;i++) for (let j=-2;j<=2;j++) {
            const d=abs(i)+abs(j);
            if (d<=2) {
                const h=eaves-3+j;
                if (!i && d<2) put(bellX,h,1,'air');
                put(bellX+i,h,0,d===2 ? gold : i ? 'blue_terracotta' : d ? glass : star);
            }
        }
    }

    // Every floor meets the same ascending switchback. Preserve a clear
    // approach beneath the gate even where a ruined wing has lost its wall.
    for(let f=0;f<levels;f++) {
        const h=f*6;
        for (let u=2;u<=(openHall && f===1 ? 5 : C);u++) {
            if (read(u,h,2)==='air') put(u,h,2,'spruce_planks');
            for(let k=1;k<=3;k++) put(u,h+k,2,'air');
        }
        for (let u=2;u<=4;u++) for (let v=3;v<=6;v++) {
            for (let k=1;k<6;k++) put(u,h+k,v,'air');
        }
        if (f<levels-1) switchback(put,stair,h);
    }
    for (let u=C-1;u<=C+1;u++) for(let v=0;v<=5;v++)
        for (let h=1;h<=3;h++) put(u,h,v,'air');
    // Windblown ivy hangs from a few battered cornices, clear of the gate.
    for (const u of [2,W-3]) {
        const top=manor && u> C ? lowerWing : terrace ? 6 : eaves;
        for (let j=0;j<3;j++) {
            const p=u+(u>C?-j:j);
            const high=top-1-(seed+j)%3;
            if (read(p,high,1)==='air' || read(p,high,0)!=='air') continue;
            ivy(p,high,0,2,4+(j+seed)%4);
        }
    }
    for (const u of [1,W-2]) {
        for (let v=3+(seed%3);v<D-2;v+=6) {
            const x=u===1?0:W-1;
            const h=u===W-2 && manor ? lowerWing : terrace ? 6 : eaves;
            ivy(x,h-1,v,u===1 ? 1:3,6);
        }
    }
}
