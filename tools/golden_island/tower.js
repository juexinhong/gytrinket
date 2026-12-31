'use strict';
const {glass, star, gilded, besideGlass} = require('./glazing');

// Local X points east, Z south. The north doorway faces the arrival bridge.
module.exports = function buildTower({set, get, room}) {
    const put = (x, y, z, id) => set(x - 76, y, z + 2, id);
    const read = (x, y, z) => get(x - 76, y, z + 2);
    const {abs, max, min, round} = Math;
    const brick = 'stone_bricks', trim = 'polished_andesite', cap = 'smooth_stone_slab';
    const carved = 'chiseled_stone_bricks', lamp = gilded;
    const stoneWall = 'stone_brick_wall[up=true]';
    const pale = 'smooth_stone', gold = 'gold_block', opal = 'ochre_froglight';
    function hash(x, y, z) {
        let h = Math.imul(x, 73856093) ^ Math.imul(y, 19349663) ^ Math.imul(z, 83492791);
        h = Math.imul(h ^ (h >>> 16), 0x45d9f3b);
        return ((h ^ (h >>> 16)) >>> 0) / 4294967296;
    }
    function masonry(x,y,z) {
        const n = hash(x,y,z);
        return n < .08 ? 'cracked_stone_bricks' : n < .18 ? 'andesite'
            : n < .22 && y < 60 ? 'mossy_stone_bricks' : brick;
    }
    function octagon(r, visit) {
        const a = round(.43*r);
        for(let x=-r; x<=r; x++) for(let z=-r; z<=r; z++) {
            const u = max(abs(x),abs(z)), v = min(abs(x),abs(z));
            const edge = max(u-r,u+v-r-a);
            if(edge<=0) visit(x,z,edge,u,v,a);
        }
    }
    const sides = [[0,-1],[1,0],[0,1],[-1,0]];
    const facing = ['north','east','south','west'];
    const step = (i, half='bottom', material='stone_brick') =>
        material + '_stairs[facing=' + facing[i%4] + ',half=' + half + ']';
    // s is the tangent (clockwise), d the distance from the axis.
    function facade(i) {
        const [dx,dz] = sides[i];
        return (s,d,y,id) => put(dx*d-dz*s,y,dz*d+dx*s,id);
    }
    function drop(wall,s,d,ceiling,length) {
        for(let j=1;j<=length;j++) wall(s,d,ceiling-j,'chain');
        wall(s,d,ceiling-length-1,'lantern[hanging=true]');
    }
    // All principal floors have one pair of ten-step flights. The tower
    // narrows gradually, so the great ribs cross multiple window levels.
    const ctx = {put,read,hash,masonry,octagon,sides,facing,facade,step,drop,room,
        brick,trim,carved,cap,lamp,stoneWall,pale,gold,opal};
    const tiers = module.exports.radii;
    const floors = module.exports.floors;
    const windowRadius=(r,v)=>v<10 ? 5 : v<12 ? 6 : r>30 ? 9 : 7;

    // Load-bearing inner and outer arch skins with recessed amber lights.
    // Mirrored diagonal bays use Manhattan distance in the bevelled corners.
    for (const [l,r] of tiers.entries()) {
        const base=floors[l], top=floors[l+1], a=round(.43*r);
        const upper=l>=3, crown=top===floors.at(-1);
        const rim=r+(crown?3:1);
        room?.({type:'tower',x:-76,z:2,base,rx:rim,rz:rim,top});
        const gates=l===0 || l===1;
        const centre=windowRadius(r,a);
        const bands = l===1 || l===3 || crown;
        if(l===0) octagon(r+1,(x,z,e)=>put(x,base,z,e===0?trim:masonry(x,base,z)));
        octagon(rim,(x,z,e,u,v)=>{
            const outside=e===0;
            put(x,top,z,outside ? pale : e===-1 ? trim :
                (u%9===0 || v%9===0) ? 'polished_andesite' : masonry(x,top,z));
            if(outside && bands) put(x,top+1,z,cap);
        });
        octagon(r,(x,z,e,u,v)=>{
            if(e < -3) return;
            const diag=v>=a;
            const along=diag ? abs(u-v) : v;
            const w=diag ? (r>=28 ? 9 : 7) : centre;
            const aperture=along<w;
            const distance=diag ? Math.ceil(along*.72) : along;
            const exit=gates && !diag;
            for(let y=base+1;y<top;y++) {
                const rise=y-base, overhead=top-y;
                const throat=2+distance;
                const open=aperture && overhead>throat && (rise>2 || exit);
                const reveal=e===-2;
                if(open) {
                    if(exit) continue;
                    // A continuous dark mullion separates the two pointed lights.
                    const window=diag?along<=4:along<=centre-2;
                    const shaft=diag?along<=1:along===0;
                    const edge=diag?along>=3:along===centre-2;
                    if(reveal && window) {
                        const ledge=rise===3 || overhead===throat+1;
                        const light=rise===4 || rise===11 || (overhead===throat+2 && !edge);
                        put(x,y,z,shaft ? (ledge?carved:trim) : ledge ? trim : light ? star : glass);
                    } else if(e===-1 && (shaft || edge)) {
                        put(x,y,z,shaft ? (rise===4?carved:stoneWall) : trim);
                    }
                } else if(e>=-2) {
                    const border=aperture && overhead===throat;
                    const course=overhead===1 || rise===1;
                    const diagonalRib=diag && along>=w && along<=w+2;
                    put(x,y,z,border ? pale : course||diagonalRib ? trim : masonry(x,y,z));
                }
            }
        });

        for(let i=0;i<4;i++) {
            const wall=facade(i);
            for (const side of [-1,1]) {
                const jamb=i+(side===1?1:3);
                // Attached vertical ribs with a lantern in a carved niche.
                for(const s of [centre,a]) {
                    const buttress=s===a;
                    const outer=r+(buttress?3:2);
                    for(let y=base+1;y<=top;y++) {
                        const k=y-base, edge=min(k,top-y);
                        for(let d=r-1;d<=outer;d++) {
                            wall(side*s,d,y,k===2 || k===16 ? carved :
                                edge<2 || d===outer ? pale : masonry(s+i,y,d));
                        }
                        if(buttress) {
                            wall(side*(s+1),r+1,y,edge===1?carved:trim);
                            wall(side*(s-1),r+1,y,edge<2?trim:brick);
                            if(k<=3 || k>=16) wall(side*(s+1),r+2,y,trim);
                        }
                    }
                    wall(side*s,outer+1,base+1,trim);
                    wall(side*s,outer+1,base+2,step(i+2));
                    wall(side*s,outer+1,top-1,step(i+2,'top'));
                    if(buttress && bands) {
                        wall(side*s,outer+1,top,trim);
                        wall(side*s,outer,top+1,carved);
                        wall(side*s,outer,top+2,'lantern');
                    }
                    if(buttress || !upper) {
                        wall(side*s,outer+1,top-4,gilded);
                        wall(side*s,outer+1,top-5,step(i+2,'top'));
                        wall(side*s,outer+1,top-3,step(i+2));
                    }
                }
                for(let k=1;k<centre;k++) {
                    wall(side*k,r+1,top-1-k,trim);
                    wall(side*k,r+1,top-2-k,step(jamb,'top'));
                    if(!gates && k>1 && k<centre-1) {
                        const left=abs(k-round(centre*.5));
                        wall(side*k,r-1,top-6-left,step(k>centre*.5?jamb:jamb+2,'top'));
                        wall(side*k,r-1,top-5-left,trim);
                    }
                }
                // Side slots extend above the landing, one for each narrow aisle.
                if(a-centre>=4) for(let h=4;h<15;h++) {
                    const s=side*round((a+centre)/2);
                    wall(s,r,base+h,h===4 || h===14 ? carved : h===13 ? star : glass);
                    wall(s,r-1,base+h,h===4 || h===14 ? trim : 'air');
                    wall(s,r+1,base+h,h===4||h===14 ? trim : stoneWall);
                }
            }
            wall(0,r+1,top-2,carved);
            if(gates) drop(wall,0,r-2,top,4);
            if(!gates) for(let k=3;k<=14;k++) wall(0,r,base+k,k===3?carved:stoneWall);
            // Cornices alternate slender and deep courses to connect the ribs.
            if(bands) for(let s=-a;s<=a;s++) {
                wall(s,r+2,top,trim);
                if(s%4===0) wall(s,r+2,top-1,step(i+2,'top'));
            }
        }
    }
    const finishBridges=require('./tower_base')(ctx);
    require('./tower_crown')(ctx);
    require('./tower_tree')(ctx);
    finishBridges();
    require('./tower_halls')(ctx,floors,tiers);
    require('./tower_portals')(ctx);
    // Low warm fill between window bays and along the pale strands of bark.
    // Vanilla light blocks have no collision or visible lamp model.
    for(let i=0;i<4;i++) {
        const [dx,dz]=sides[i];
        for(let s=-58;s<=58;s+=4) for(let y=40;y<243;y+=4) {
            const h=y+round(hash(i,y,s)*2);
            for(let d=65;d>=14;d--) {
                const x=dx*d-dz*s, z=dz*d+dx*s;
                const block=read(x,h,z);
                if(block==='air' || block.startsWith('light[')) continue;
                const bark=block.includes('_wood[');
                const edge=block===pale || block===trim || block===carved;
                if(!bark && !edge || !bark && hash(x,h,z)<.4) break;
                if(read(x+dx,h,z+dz)==='air' && !besideGlass(read,x+dx,h,z+dz)) {
                    put(x+dx,h,z+dz,bark ? 'light[level=13]' : 'light[level=11]');
                }
                break;
            }
        }
    }
};

// Local Y values are floor blocks. Keep world-generation and route tests in sync.
module.exports.radii=[36,34,32,29,26,23,21];
module.exports.floors=module.exports.radii.map((_,i)=>32+20*i).concat(172);
