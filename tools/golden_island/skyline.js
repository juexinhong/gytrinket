'use strict';

// Upper streets on the two sides of the gorge. X increases to the left in the
// north gate view. Keep Y as the block underfoot, including on the stairs.
const {abs,min,max,floor,round,ceil,sqrt}=Math;
const trim='polished_andesite', stone='stone_bricks', key='chiseled_stone_bricks';
const pale='smooth_stone', slab='smooth_stone_slab', dark='polished_deepslate';
const slate='deepslate_tiles', gold='gold_block', leaf='azalea_leaves[persistent=true]';
const {glass, star, paneX, paneZ, starX, starZ, gilded, besideGlass} = require('./glazing');
const stair=(face,top=false,material='stone_brick') =>
    material+'_stairs[facing='+face+(top?',half=top]':']');

function noise(x,y,z) {
    const n=Math.imul(x,73856093)^Math.imul(y,19349663)^Math.imul(z,83492791);
    return Math.imul(n^(n>>>13),1274126177)>>>0;
}
function ashlar(x,y,z) {
    const n=noise(x,y,z)%100;
    return n<9?'cracked_stone_bricks':n<14?'andesite':n<17?'mossy_stone_bricks':stone;
}

module.exports=function skyline({get,set:write,ground,room},lots) {
    function set(x,y,z,id) {
        if(y>(roofs.get(column(x,z))??-65)+2) write(x,y,z,id);
    }
    const routes=new Map();
    const empty=(x,y,z)=>get(x,y,z)==='air'||get(x,y,z).startsWith('light[');
    // Resolve fill lights after all projecting gables have their final glazing.
    const lights=[];
    function lamp(x,y,z,n=12) {
        if(empty(x,y,z)) lights.push([x,y,z,n]);
    }
    function post(x,y,z,gilded=false) {
        set(x,y+1,z,key);
        if(gilded) set(x,y+2,z,gold);
        set(x,y+(gilded?3:2),z,'lantern');
    }
    function checkpoint(x,y,z,dir='') {
        routes.set(column(x,z)*512+y,[x,y,z,dir]);
    }
    function tread(x,y,z,dir='',material=stone) {
        set(x,y,z,dir?stair(dir):material);
        for(let h=1;h<=3;h++) set(x,y+h,z,'air');
        checkpoint(x,y,z,dir);
    }
    function ivy(x,y,z,n) {
        for(let k=0;k<n;k++) {
            if(!empty(x,y-k,z)) break;
            set(x,y-k,z,k<2||k%5===2?leaf:'vine[south=true]');
            if(k<2 && empty(x+1,y-k,z)) set(x+1,y-k,z,leaf);
        }
    }

    // Keep the old lanes, doors and pitched roofs. Only the piers in the
    // streets descend to grade. Above a house they end on a transverse rib.
    const roofs=new Map(), entries=new Set();
    const column=(x,z)=>x*1024+z;
    const frontage=require('./frontage'), windows=frontage(get,lots,column);
    for(const {x,y,z,w,d,floors,front} of lots) {
        if(z>=40 || z+d<-122) continue;
        const [dx,dz]={north:[0,-1],east:[1,0],south:[0,1],west:[-1,0]}[front];
        for(let k=0;k<=6;k++) for(let i=-2;i<=2;i++) {
            entries.add(column(x+(1+dx)*(w-1)/2+k*dx+i*dz,z+(1+dz)*(d-1)/2+k*dz+i*dx));
        }
        let roof=y+6*floors;
        for(let a=x;a<x+w;a++) for(let b=z;b<z+d;b++)
            for(let h=y+6*floors+18;h>roof;h--) if(!empty(a,h,b)) { roof=h; break; }
        for(let a=x;a<x+w;a++) for(let b=z;b<z+d;b++) roofs.set(column(a,b),roof);
    }
    function pier(x,z,top,limit=-48,edge=false) {
        const floorY=ground(x,z)+1;
        const crossLane=(x>=-118 && x<=-115 && z>=-54 && z<=-33) ||
            (x>=20 && x<=23 && z>=-87 && z<=-86) || (x===23 && z>=-123 && z<=-64) ||
            (z>=-85 && z<=-84 && x>=23 && x<=54) ||
            (x>=159 && x<=160 && z>=-32 && z<=-8);
        const passage=crossLane || entries.has(column(x,z)) || get(x,floorY,z).startsWith('stone_brick_stairs[');
        const foot=max(floorY+(passage?7:0),limit,(roofs.get(column(x,z))??-60)+4);
        const low=frontage.pierFoot(windows.get(column(x,z)),foot,top);
        for(let y=top;y>=low;y--) {
            if(!empty(x,y,z)) break;
            const band=(top-y)%15;
            set(x,y,z,band===2||band===13?key:band<=3?trim:edge?pale:ashlar(x,y,z));
        }
    }
    // A stone ring one block in front of the darker vault. The rise increases
    // towards each pier, with inverted stairs forming the intrados.
    function arch(from,to,h,north,south,rise,landing,west=false) {
        const half=(to-from)/2, bridge=!!landing, centre=(north+south)/2;
        for(let x=from;x<=to;x++) {
            const d=min(x-from,to-x);
            const t=1-d/half;
            const top=typeof h==='function'?h(x):h;
            const chord=typeof h==='function'?h(from)+(h(to)-h(from))*(x-from)/(to-from):top;
            const depth=landing?.(x)?4:max(2,round(2+top-chord+rise*(1-sqrt(max(0,1-t*t)))+.16*rise*t));
            const dir=x<from+half?'west':'east';
            for(let z=north;z<=south;z++) {
                const edge=z===north || z===south;
                for(let k=1;k<=depth;k++) {
                    // The west arches are seen almost end-on through the mist.
                    // Recess a dark course behind the existing pale stone ring.
                    const soffit=west && z<south && k>=max(2,depth-1);
                    const id=soffit?(k===depth?'polished_blackstone':slate):
                        edge && (k===depth || k===1)?trim:k===depth?dark:ashlar(x,top-k,z);
                    set(x,top-k,z,id);
                }
                if(d<=1 && !landing?.(x) && (!bridge || abs(z-centre)<=1))
                    pier(x,z,top-depth-1,-48,bridge?abs(z-centre)===1:edge && d===0);
            }
            for(const z of [north-1,south+1]) {
                const inward=z<north?'south':'north';
                const sunlit=west && z<north;
                set(x,top-1,z,stair(inward,true,sunlit?'smooth_quartz':'polished_andesite'));
                set(x,top-depth,z,d>=half-.5?key:pale);
                if(bridge && d>1 && d%3===0) lamp(x,top-depth,z+(z<north?-1:1),13);
                if(d>0 && d<half-.5) set(x,top-depth-1,z,stair(dir,true,sunlit?'polished_blackstone':'polished_andesite'));
                // Above an old roof the neighbouring rib may end early.
                // Tie its visible shallow return back to the cornice.
                const inside=z===north-1?north:south;
                if(empty(x,top-depth,inside)) for(let k=2;k<depth;k++) set(x,top-k,z,trim);
                if(!d && !landing?.(x)) {
                    if(!bridge) pier(x,z,top-depth-1,-48,true);
                    set(x,top-depth,z,key);
                    set(x,top-depth+1,z,trim);
                    if(bridge) {
                        const sign=z<north?1:-1;
                        for(let j=1;j<=3;j++) {
                            set(x,top-depth-j,z+sign*j,trim);
                            set(x,top-depth-j+1,z+sign*j,stone);
                        }
                    }
                }
                if((x-from)%5===2) lamp(x,top-3,z+(z<north?-1:1),12);
            }
        }
    }

    // Freestanding flights fit in the broad cross streets. Consecutive runs
    // share a landing, but never a tread, so both are three blocks wide.
    function switchback(left,y0,runs) {
        const right=left+10;
        for(let j=0;j<=runs;j++) {
            const y=y0+13*j, z0=j%2?-20:-37;
            for(let x=left;x<=right;x++) for(let z=z0;z<=z0+3;z++) {
                if(y<=ground(x,z)) continue;
                const side=x===left||x===right;
                if(j) set(x,y-1,z,side?trim:ashlar(x,y,z));
                if(side || x===left+5 && z===-34 || j>0 && j<runs && z===(j%2?-17:-37)) set(x,y,z,trim);
                else tread(x,y,z,'',x===left+5?key:ashlar(x,y,z));
                if(j>0 && j<runs && z===(j%2?-17:-37) && !side)
                    set(x,y+1,z,slab);
            }
            if(j===runs) break;
            const sign=j%2?-1:1, cx=left+(j%2?8:2);
            for(let i=1;i<=13;i++) for(let w=-2;w<=2;w++) {
                const x=cx+w, h=y+i, z=(sign>0?-34:-20)+i*sign;
                set(x,h-1,z,abs(w)===2?pale:stone);
                if(abs(w)<2) tread(x,h,z,sign>0?'south':'north');
                else {
                    set(x,h,z,trim);
                    if(i%6===1) post(x,h,z);
                    else set(x,h+1,z,slab);
                }
            }
        }
        const top=y0+runs*13;
        for(const x of [left,right]) {
            for(const z of [-37,-34,-28,-21,-17]) for(let y=y0;y<=top;y++) {
                if(y<=ground(x,z) || y<=(roofs.get(column(x,z))??0)+2) continue;
                const b=(y-y0)%13;
                set(x,y,z,b===0?key:b===1||b===12?pale:ashlar(x,y,z));
            }
            for(let y=y0+13;y<=top;y+=13) for(let z=-37;z<=-17;z++) {
                set(x,y,z,trim);
                if(z%6===0) set(x,y-1,z,stair(x===left?'east':'west',true));
            }
            for(const z of [-37,-17]) post(x,top,z,true);
        }
        for(let y=y0;y<=top;y++) {
            for(const z of [-34,-27,-21]) set(left+5,y,z,(y-y0)%13===0?key:trim);
            if((y-y0)%6===1) lamp(left+4,y,-27,14);
        }
        // Along the mountain side the final landing opens towards the bridge.
        const px=left+(runs%2?8:2);
        for(let z=-34;z<=-17;z++) for(let w=-2;w<=2;w++) {
            const x=px+w;
            if(z>=-33&&z<=-21) set(x,top-1,z,stone);
            if(abs(w)<2) tread(x,top,z,'',w?stone:trim);
            else if(z>=-33&&z<=-21) {
                set(x,top,z,trim);
                set(x,top+1,z,slab);
            }
        }
    }

    // Open pavilions at the changes in pitch of the viaducts. The centre is
    // clear at deck height. The skylight and the suspended lamp share an axis.
    function pavilion(cx,z0,y,r,h,broken=false) {
        room?.({type:'pavilion',x:cx,z:z0,base:y,rx:r,rz:r,eaves:y+h,top:y+h+r+3});
        for(let i=-r;i<=r;i++) for(let k=-r;k<=r;k++) {
            const x=cx+i,z=z0+k,a=max(abs(i),abs(k)),b=min(abs(i),abs(k));
            if(a===r) {
                for(let j=1;j<=h;j++) {
                    if(b===r || j>=h-max(0,b-1)) {
                        const id=j===2||j===h-3?key:j===h || b===r?pale:trim;
                        set(x,y+j,z,id);
                    }
                }
                if(b===r) {
                    for(let j=-2;j<=0;j++) if(empty(x,y+j,z)) set(x,y+j,z,trim);
                    post(x,y+h,z);
                    lamp(x,y+h-1,z+Math.sign(k),14);
                }
                else set(x,y+h+1,z,slab);
            }
            if(broken && i>0 && k>0) continue;
            for(let j=0;j<=1;j++) set(x,y+h+r-a+j,z,
                !a?glass:b===a?trim:j?slate:dark);
        }
        for(let i=1-r;i<4;i++) set(cx,y+h-i,z0,'chain');
        set(cx,y+h-4,z0,'lantern[hanging=true]');
        for(const i of [-r+1,r-1]) lamp(cx+i,y+h-2,z0-r-1,14);
        for(const s of [-1,1]) for(let k=-r;k<=r;k++) {
            if(broken && k>0 && s>0) continue;
            set(cx+k,y+h,z0+s*(r+1),stair(s>0?'north':'south',false,'polished_andesite'));
            set(cx+s*(r+1),y+h,z0+k,stair(s>0?'west':'east',false,'polished_andesite'));
        }
        if(!broken) {
            set(cx,y+h+r+2,z0,gold);
            set(cx,y+h+r+3,z0,'lightning_rod');
        }
    }

    function viaduct(points,courts) {
        const east=points[0][0]===-42;
        const turn=east?-42:-110;
        const centre=-17;
        // First head north around the gallery enclosing the tower.
        for(let z=centre-3;z<=5;z++) for(let w=-3;w<=3;w++) {
            const x=turn+w, onSide=abs(w)===3;
            const edge=onSide && z>centre+3 && (z<-1 || x===(east?turn+3:turn-3));
            for(let h=110;h<=112;h++) set(x,h,z,h===110?stone:onSide?pale:trim);
            if(edge) {
                if(z%6===0) post(x,112,z);
                else set(x,113,z,slab);
            } else if(z>centre+3 && (!onSide || z>=-1)) tread(x,112,z,'',w?stone:trim);
        }
        for(const z of [centre,-4]) for(const i of [-2,2]) pier(turn+i,z,109);
        for(let i=1;i<points.length;i++) {
            const [a,h0]=points[i-1],[b,h1]=points[i];
            // Keep the slope even across the arch. A short level turn at each
            // pier allows the canopy to straddle the handrail.
            const height=x=>round(h0+(h1-h0)*min(1,max(0,(x-a-1)/(b-a-2))));
            arch(a,b,height,centre-3,centre+3,10,x=>x>=20 || x<=-188,!east);
            for(let x=a;x<=b;x++) {
                const y=height(x);
                const dir=height(x-1)<y?'east':height(x+1)<y?'west':'';
                const d=min(x-a,b-x);
                for(let k=-3;k<=3;k++) {
                    const z=centre+k;
                    if(abs(k)<3) tread(x,y,z,dir,abs(k)===2?trim:ashlar(x,y,z));
                    else {
                        set(x,y,z,pale);
                        const sign=k<0?-1:1;
                        if(!d || d===floor((b-a)/2)) post(x,y,z,true);
                        else set(x,y+1,z,dir?stair(dir,false,'polished_andesite'):slab);
                        // Keep the original slab and stair profiles. Only the
                        // north lip of the western crossing catches the light.
                        const sunlit=!east && sign<0;
                        const lip=sunlit?'smooth_quartz_slab':slab;
                        set(x,y,z+sign,dir?stair(dir,false,sunlit?'smooth_quartz':'polished_andesite'):lip+'[type=top]');
                        if(sunlit && x===a+floor((b-a)/2)) set(x,y+1,z,gilded);
                        if(x%4===0) lamp(x,y-1,z+2*sign,14);
                        if(d===floor((b-a)/2)) {
                            set(x,y+1,z+sign,stair(sign<0?'south':'north',true,'polished_andesite'));
                            lamp(x,y+2,z+sign,14);
                        }
                    }
                }
            }
            if(i%2===0) ivy(a,height(a)-1,centre-5,6+i);
        }
        for(const [x,y,h,broken] of courts) pavilion(x,centre,y,3,h,broken);
        // The long approaches turn through the balustrade at each end.
        for(const [x,y] of [points[0],points.at(-1)]) {
            const tower=x===turn;
            const cx=tower?turn:east?23:-191;
            for(let w=-1;w<=1;w++) for(let z=centre-3;z<=centre+3;z++)
                tread(cx+w,y,z,'',w?stone:trim);
        }
    }

    switchback(21,32,4);
    // The upper western lane meets the last broad step of the old embankment.
    arch(-199,-187,49,-37,-33,5);
    for(let x=-199;x<=-187;x++) for(let z=-37;z<=-33;z++) {
        if(z===-37||z===-33 || z===-34 && x<=-189) set(x,49,z,trim);
        else tread(x,49,z,'',ashlar(x,49,z));
    }
    switchback(-199,49,5);
    viaduct([[-42,112],[-27,106],[-11,98],[3,91],[23,84]],
        [[-27,106,9],[-11,98,8]]);
    viaduct([[-191,114],[-175,116],[-157,109],[-141,105],[-125,109],[-110,112]],
        [[-175,116,12],[-125,109,10,true]]);

    // A roofed street uses the fronts and backs of the old plots as its
    // abutments. The space between the ribs stays open to the lane below.
    function shelf(left,right,north,south,y,count) {
        const width=right-left;
        for(let bay=0;bay<count;bay++) {
            const a=left+round(width*bay/count), b=left+round(width*(bay+1)/count);
            for(const z of [north+1,south-3]) arch(a,b,y,z,z+2,6);
            if(south-north>=19) {
                const z=round((north+south)/2);
                arch(a,b,y,z-1,z+1,5);
            }
        }
        for(let x=left;x<=right;x++) for(let z=north;z<=south;z++) {
            const edge=x===left||x===right||z===north||z===south;
            set(x,y,z,edge?trim:ashlar(x,y,z));
            if(edge || x%6===0) set(x,y-1,z,edge?pale:stone);
            if(z===north && (x-left)%6===2) lamp(x,y-2,z-1);
        }
    }

    // Two rows of genuine arches enclose the aisle. A third, recessed skin
    // contains narrow amber lancets. Leave a door or a lost bay in every hall.
    function cloister(left,right,north,south,base,top,count,breach=-1) {
        const height=top-base;
        const span=right-left;
        const sill=north+min(6,south-north-3);
        for(let j=0;j<count;j++) {
            const a=left+round(span*j/count), b=left+round(span*(j+1)/count);
            const half=(b-a)/2, seed=noise(a,base,north);
            const door=j===breach || j===count-1;
            for(let x=a;x<=b;x++) {
                const d=min(x-a,b-x), t=abs(x-a-half);
                const cut=top-2-round(4*(t/half)**2);
                const pier=d===0;
                const eroded=j===breach && d>0;
                const end=eroded?base+1+floor((x-a)*.6)+(noise(x,j,base)%3):top;
                const dir=x<a+half?'west':'east';
                // Staggered shadow line, squared capitals and a projecting keystone.
                for(let y=base+1;y<end;y++) {
                    const h=y-base;
                    const block=h===2||y===top-6?key:pale;
                    if(pier || y>=cut || d===1 && h===1) {
                        for(let z=north;z<=north+2;z++)
                            set(x,y,z,pier&&z===north?block:y===cut?trim:ashlar(x,y,z));
                        set(x,y,south,pier?trim:ashlar(x,y,south));
                    }
                    if(pier) {
                        set(x,y,north-1,h===2||y===top-5?key:h<4 || y>top-5?trim:pale);
                        if(h===2 || y===top-5) set(x,y,north-2,stair('south',h>2,'polished_andesite'));
                    } else if(y===cut) {
                        set(x,y,north-1,t<1?key:pale);
                        if(t>0) set(x,y-1,north,stair(dir,true,'polished_andesite'));
                    }
                    if(y===top-1) set(x,y,north-1,stair('south',true,'polished_andesite'));
                    if(door && t<=1.5 && (eroded || h<=6-floor(t))) continue;
                    const aperture=t<=1.5 && h>=3 && h<=height-3-ceil(t);
                    if(aperture && (seed%5 || j===0)) {
                        const bar=t===0 && half>=5;
                        set(x,y,sill,bar?dark:h===height-3-ceil(t)?star:glass);
                        if(bar) set(x,y,sill+1,trim);
                        if(!bar && h===3) set(x,y,sill-1,stair('south',true));
                        if(t>=1 && h===height-4) set(x,y,sill-1,stair(dir,true));
                    } else {
                        set(x,y,sill,h===2 || pier?trim:ashlar(x,y,sill));
                        if(pier) set(x,y,sill-1,h===2?key:stone);
                    }
                }
                if(eroded) {
                    if(!empty(x,end-1,sill)) set(x,end,sill,slab);
                    if(d===1) for(let z=north;z<=north+2;z++)
                        set(x,base+1,z,z===north?trim:stone);
                    continue;
                }
                for(let z=north-1;z<=south;z++) {
                    set(x,top,z,z<=north||z===south?pale:ashlar(x,top,z));
                    if(z===south || z===sill || z===north+1) set(x,top-1,z,trim);
                }
                if(pier) {
                    const h=2+noise(x,top,north)%3;
                    for(let k=1;k<=h;k++) set(x,top+k,north-1,k===h?key:pale);
                    set(x,top+h+1,north-1,gold);
                    set(x,top+h+2,north-1,'lantern');
                    lamp(x,top-3,north-3,13);
                    lamp(x,base+5,north-3,12);
                    if(seed%4===1) ivy(x,top-4,north-3,7+seed%6);
                } else {
                    set(x,top+1,north-1,slab);
                    if(t<.6) {
                        lamp(x,top-2,north-3,13);
                        if(seed%3!==2) {
                            set(x,top-1,north+3,'chain');
                            set(x,top-2,north+3,'lantern[hanging=true]');
                        }
                    }
                }
            }
        }
    }

    // A pitched school or chapel in local coordinates. Nearer gables carry a
    // two-step silver rake, dark slate slopes, recessed glazing and a west door.
    function gable(cx,north,base,r,length,h,ruin=false) {
        const south=north+length-1, top=base+h;
        const span=r-1;
        // Off-centre so the two halls with interior stairs test the floor.
        checkpoint(cx-1,base,north+floor(length/2)-2);
        for(let a=-r;a<=r;a++) {
            const x=cx+a, u=abs(a), dir=a<0?'east':'west';
            const rise=r-u;
            for(let z=north;z<=south;z++) {
                const edge=z===north||z===south, back=z===north?1:-1;
                const lip=z===north+1||z===south-1;
                const side=z-north, end=south-z;
                const foot=min(side,end);
                if(!edge) set(x,base,z,u===r?trim:u===span?stone:'spruce_planks');
                if(u===span && foot>=1) for(let j=1;j<=h;j++) {
                    const jamb=side%5===1 || end===1;
                    const westDoor=a<0 && abs(side-floor(length/2))<=1;
                    const opening=westDoor && j<=4-abs(side-floor(length/2));
                    if(opening) {
                        // Some chapels share a wall with an earlier cloister.
                        // Cut the threshold through the old masonry too.
                        set(x,base+j,z,'air');
                        set(x-1,base+j,z,'air');
                        continue;
                    }
                    const light=side%5===3 && j>=3 && j<=h-2;
                    const y=base+j;
                    set(x,y,z,light?(j===h-2?starZ:paneZ):j===2 || jamb?trim:ashlar(x,y,z));
                    if(jamb) set(x+Math.sign(a),y,z,j===2||j===h-1?key:pale);
                    if(light) set(x+Math.sign(a),y,z,'iron_bars[north=true,south=true]');
                }
                if(lip && u<span) {
                    const inward=z===north+1?1:-1;
                    const rear=inward<0;
                    for(let j=1;j<=h+rise-1;j++) {
                        const y=base+j, flank=abs(u-(span-2));
                        const lancet=(u<=1 && j>=h-2 && j<=h+r-3-u) ||
                            (r>5 && !flank && j>=3 && j<=h-2);
                        if(rear && u<=1 && j<=4-u) {
                            set(x,y,z,'air');
                            continue;
                        }
                        if(lancet) {
                            set(x,y,z,j===(u<=1?h+r-3-u:h-2)?starX:paneX);
                            if(!u || j===h+1) set(x,y,z-inward,'iron_bars[east=true,west=true]');
                        } else {
                            set(x,y,z,j===2||j===h?trim:ashlar(x,y,z));
                            if(u===2 && j>=h-3 && j<=h+r-4)
                                set(x,y,z-inward,j===h-3?key:trim);
                        }
                    }
                }
                if(edge) {
                    if(u===span) {
                        for(let j=1;j<=h+1;j++)
                            set(x,base+j,z,j===2||j===h?key:pale);
                        if(!ruin || a>0) post(x,top+1,z);
                    } else if(u<span) {
                        set(x,base+1,z,trim);
                        if(z===south && u<=1) set(x,base+1,z,'air');
                        if(u>1) set(x,top,z,stair(back>0?'south':'north',true,'polished_andesite'));
                        else set(x,top-3,z,stair(back>0?'south':'north',true,'polished_andesite'));
                    }
                }
                const roof=top+rise+1;
                if(ruin && a>0 && abs(a-3)+abs(side-6)<=2) continue;
                if(edge) {
                    if(u>0) set(x,roof-1,z,stair(a<0?'west':'east',true,'polished_andesite'));
                    set(x,roof,z,u?stair(dir,false,'polished_andesite'):pale);
                    set(x,roof+1,z,!u?gold:slab);
                } else {
                    set(x,roof-1,z,lip?trim:dark);
                    set(x,roof,z,u?stair(dir,false,'deepslate_tile'):slate);
                    if(!u) set(x,roof+1,z,'deepslate_tile_slab');
                }
                if(!rise && !edge) {
                    set(x,top,z,stair(dir,true));
                    set(x,top-1,z,stair(dir,false,'polished_andesite'));
                }
            }
        }
        for(const x of [cx-r+1,cx+r-1]) {
            lamp(x,top-2,north-2,13);
            lamp(x,base+2,north-2,12);
        }
        for(const z of [north+3,south-3]) {
            set(cx,top,z,'stripped_dark_oak_log[axis=x]');
            for(let a=1;a<span;a++) for(const s of [-1,1])
                set(cx+s*a,top,z,'stripped_dark_oak_log[axis=x]');
            set(cx,top-1,z,'chain');
            set(cx,top-2,z,'lantern[hanging=true]');
        }
        for(let z=north+3;z<south-2;z++) {
            const x=cx+r-2;
            set(x,base+1,z,'spruce_planks');
            set(x,base+2,z,'bookshelf');
            set(x,base+3,z,'bookshelf');
            set(x,base+4,z,'dark_oak_slab');
        }
        lamp(cx,top+r,north-1,13);
        if(ruin) ivy(cx-r+1,top-1,north-1,6);
        room?.({type:'gable',x:cx,z:(north+south)/2,base,rx:r,rz:(length-1)/2,eaves:top,top:top+r+2});
    }

    // The old roofs step up by different amounts on either side of each
    // alley. Each terrace has its own width, setback and number of bays.
    // [west, east, lower facade, upper facade, street, lower bays, upper bays]
    const terraces=[
        [32,54,-58,-50,84,2,2],
        [54,81,-54,-48,98,3,2],
        [81,105,-60,-52,112,2,3],
        [105,134,-51,-45,126,3,3],
        [134,157,-48,-43,140,3,2],
        [157,183,-45,-42,154,2,3]
    ];
    for(const [left,right,north,upper,y,n,m] of terraces) {
        const foot=y-16;
        shelf(left,right,north-1,-36,foot,n);
        cloister(left,right,north,-36,foot,y,n);
        cloister(left,right,upper,-36,y,y+14,m,left===105?1:-1);
        if(left===134||left===54) {
            const cx=left+floor((right-left)/2);
            pavilion(cx,upper+4,y+14,3,left===54?8:10,left===54);
        }
    }
    // The inner ridge is seen in the gaps between the high halls.
    shelf(25,32,-58,-38,68,1);
    cloister(25,32,-57,-38,68,84,1);
    gable(37,-54,84,5,12,6);
    gable(49,-48,98,4,11,6,true);
    gable(96,-49,126,6,13,7);
    gable(165,-41,168,5,9,6,true);

    // Ascend behind the upper arches. The heads of the flights align with
    // the next terrace and the roof of the preceding one.
    function ascent(left,right,y0,y1,z0) {
        const start=left+floor((right-left-(y1-y0))/2);
        const h=x=>y0+min(y1-y0,max(0,x-start));
        arch(left,right,h,z0-3,z0+3,7);
        for(let x=left;x<=right;x++) {
            const y=h(x),dir=h(x-1)<y?'east':'';
            const landing=abs(x-left)<=3 || abs(x-right)<=3;
            for(let z=z0-4;z<=z0+4;z++) {
                const side=abs(z-z0)===4;
                if(side) {
                    set(x,y,z,pale);
                    if(!landing || z>z0) {
                        if(x%6===0) post(x,y,z);
                        else set(x,y+1,z,slab);
                    } else if(z<z0) set(x,y,z-1,trim);
                } else tread(x,y,z,dir,abs(z-z0)===3?trim:ashlar(x,y,z));
            }
        }
    }
    for(const [left,right,,,y] of terraces) ascent(left,right,y,y+14,-31);
    // A few more modest buildings turn the back of the stair into a street
    // when seen from the southern wards or the high tower balconies.
    for(const [x,y,w,z,depth] of [[55,98,15,-26,12],[86,112,19,-26,15],
        [112,126,17,-26,16],[138,140,23,-26,13],[168,154,19,-26,16]]) {
        const r=floor(w/2);
        shelf(x-r,x+r,z,z+depth,y,2);
        gable(x,z+1,y,r-1,depth-1,7,x===112);
        for(let i=x-r;i<x-r+3;i++) set(i,y,z-1,trim);
    }

    // Lower library walk. Its dark tiled roofs cut into the bright stone
    // arcades behind them. Two halls share a narrow terrace above the old lane.
    shelf(26,54,-85,-68,64,2);
    gable(33,-83,64,5,11,7);
    gable(47,-80,64,6,12,8,true);
    shelf(26,55,-105,-86,66,2);
    gable(33,-96,66,6,11,6,true);
    gable(48,-104,66,7,15,8);
    shelf(55,90,-72,-59,77,3);
    cloister(56,89,-71,-60,77,90,3);
    gable(62,-70,90,5,10,6,true);
    pavilion(82,-66,90,4,9);
    for(let x=42;x<=61;x++) {
        const y=64+min(13,max(0,x-46));
        for(let z=-68;z<=-64;z++) {
            const side=z===-68||z===-64;
            set(x,y-1,z,stone);
            if(!side) tread(x,y,z,x>46 && x<60?'east':'',trim);
            else {
                set(x,y,z,pale);
                if(x%6===0) post(x,y,z);
                else set(x,y+1,z,slab);
            }
        }
    }
    // A second, shorter ascent reaches the outside of the cliff from the
    // book quarter. Its three changes of slope leave long level thresholds.
    const lip=z=>84-min(11,max(0,-z-42))-min(9,max(0,-z-60))+min(2,max(0,-z-85));
    for(let z=-105;z<=-37;z++) {
        const y=lip(z);
        const dir=lip(z-1)<y?'south':lip(z+1)<y?'north':'';
        const d=abs((z+105)%13-6);
        for(let x=21;x<=25;x++) {
            const edge=x===21;
            const depth=1+floor(d*d/10);
            for(let k=1;k<=depth;k++) set(x,y-k,z,k===depth?trim:ashlar(x,y-k,z));
            if(edge) {
                set(x,y,z,pale);
                if(!d) post(x,y,z,true);
                else set(x,y+1,z,slab);
                if(d===6) pier(x,z,y-depth-1,32,true);
            } else tread(x,y,z,dir,x===25?trim:ashlar(x,y,z));
        }
    }
    // The western silhouette rises behind the shorter bridge. The near
    // end is deliberately low so the return arches read against the valley.
    shelf(-187,-168,-32,-22,92,3);
    cloister(-187,-168,-31,-22,92,110,3);
    cloister(-187,-168,-31,-22,110,126,3,1);
    gable(-177,-30,126,6,10,7);
    shelf(-187,-166,-8,6,100,2);
    cloister(-187,-166,-7,5,100,116,2);
    pavilion(-181,-2,116,4,11);
    for(let x=-178;x<=-172;x++) for(let z=-14;z<=-8;z++) {
        const d=abs(x+175);
        set(x,115,z,stone);
        if(d<3) {
            tread(x,116,z,'',trim);
            if(z===-8) for(let h=120;h<=123;h++) set(x,h,z,'air');
        }
        else {
            set(x,116,z,pale);
            set(x,117,z,slab);
        }
    }

    // View from the gate: a deep, inhabited west face under the stepped walk.
    // The two rows of lancets turn the long bridge piers into a covered street.
    shelf(21,33,-118,-106,44,1);
    gable(27,-117,44,6,12,17);
    for(let x=21;x<=33;x++) {
        set(x,53,-118,x===27?key:pale);
        set(x,52,-118,stair('south',true,'polished_andesite'));
        if(x%5===2) post(x,53,-118,true);
        else set(x,54,-118,slab);
        for(let z=-117;z<=-106;z++) {
            const side=x===21 || x===33;
            if(side) set(x,53,z,trim);
            if(!side && z>-116 && z<-107 && x>=29) set(x,53,z,'spruce_planks');
            if(x===29 && z>-116 && z<-107) set(x,54,z,'dark_oak_fence[north=true,south=true]');
        }
    }
    for(let z=-105;z<=-81;z++) {
        for(let x=21;x<=25;x++) set(x,44,z,x===21?pale:ashlar(x,44,z));
    }
    for(const [a,b] of [[-105,-96],[-96,-86],[-86,-75]]) {
        const half=(b-a)/2;
        for(let z=a;z<=b;z++) {
            const t=abs(z-a-half),d=min(z-a,b-z);
            const end=lip(z)-3, cut=end-1-round(5*(t/half)**2);
            for(let y=45;y<=end;y++) {
                const window=t<=1.5 && y>=47 && y<=end-2-ceil(t);
                if(window) {
                    set(25,y,z,y===52||y===57?dark:y===end-2-ceil(t)?star:glass);
                    if(t<1) set(24,y,z,'iron_bars[north=true,south=true]');
                } else {
                    set(25,y,z,!d||y===46?trim:ashlar(25,y,z));
                }
                if(!d || y>=cut) {
                    set(21,y,z,y===cut || !d?pale:trim);
                    set(22,y,z,y===cut?trim:stone);
                    if(d && t>0 && y===cut) set(21,y-1,z,stair(z<a+half?'north':'south',true));
                }
            }
            if(!d) {
                if(z<=-84) pier(21,z,43,33,true);
                set(21,46,z,key);
                set(21,56,z,key);
                set(21,57,z,'lantern');
                lamp(22,51,z,13);
                lamp(22,59,z,14);
            } else if(z<=-84) set(21,45,z,slab);
            if(z===-103||z===-94||z===-83) {
                set(23,end+1,z,'chain');
                set(23,end,z,'lantern[hanging=true]');
            }
        }
    }
    // This short stair rises beside the through street at X23. A balcony
    // inside the hall overlooks the reading room.
    for(let x=21;x<=22;x++) for(let i=0;i<=12;i++) {
        const z=-71-i, y=32+i;
        if(i>=2) set(x,y-1,z,stone);
        tread(x,y,z,i?'north':'');
    }
    for(let x=22;x<=24;x++) for(let z=-105;z<=-84;z++)
        tread(x,44,z,'',x===22?trim:stone);
    for(let z=-109;z>=-115;z--) {
        set(23,45,z,'bookshelf');
        set(23,46,z,'bookshelf');
        set(23,47,z,'spruce_slab');
    }
    for(let j=0;j<9;j++) {
        const z=-108-j,y=45+j;
        if(j) set(27,y-1,z,'spruce_planks');
        tread(27,y,z,'north');
    }
    for(let x=28;x<=30;x++) for(let z=-116;z<=-114;z++)
        tread(x,53,z,'',trim);
    for(const z of [-112,-109]) {
        set(29,52,z,'chain');
        set(29,51,z,'lantern[hanging=true]');
    }

    // Gables in front of the west bridge form a lower, broken horizon. A
    // short colonnade under them overlooks the older west viaduct.
    shelf(-151,-118,-38,-26,75,3);
    gable(-142,-37,75,7,12,9,true);
    gable(-124,-35,75,5,10,7);

    // Low, broad light on the outer ribs. Keep the deep windows and the
    // slate roof planes dark; only the stone returns receive the fill.
    function bounce(x,y,z,dx,dz,depth) {
        for(let t=0;t<depth;t++,x+=dx,z+=dz) {
            if(empty(x,y,z)) continue;
            const id=get(x,y,z);
            const westRib=z===-21 && x>=-191 && x<=-110 &&
                (id.startsWith('smooth_quartz_stairs[') || id.startsWith('polished_blackstone_stairs['));
            if(id===pale||id===trim||id===key||id===stone||id.includes('andesite_stairs')||westRib) {
                lamp(x-dx,y,z-dz,11+noise(x,y,z)%3);
            }
            break;
        }
    }
    for(let x=22;x<186;x+=4) for(let y=42;y<188;y+=4)
        bounce(x,y+noise(x,y,0)%3,-124,0,1,114);
    for(let z=-118;z<=-18;z+=4) for(let y=42;y<190;y+=4)
        bounce(21,y+noise(z,y,0)%3,z,1,0,158);
    for(let x=-197;x<=-118;x+=4) for(let y=48;y<150;y+=4)
        bounce(x,y+noise(x,y,0)%3,-56,0,1,52);

    // Across the old lower bridge, fragments of a third hill recede behind
    // the last two spans. An open crosswalk leads to its upper gallery.
    shelf(14,35,12,33,82,2);
    cloister(14,35,13,33,82,98,2);
    cloister(14,35,19,32,98,112,3,0);
    pavilion(27,23,112,3,7,true);
    shelf(35,63,14,32,98,3);
    cloister(35,63,15,32,98,114,3);
    cloister(35,63,21,32,114,128,2);
    gable(49,19,128,5,13,6,true);
    shelf(63,89,11,32,112,2);
    cloister(63,89,12,32,112,127,2);
    cloister(63,89,17,32,127,141,3,1);
    // Seat all four corners on the surviving bay east of the breach.
    pavilion(84,22,141,4,9);
    for(let z=-27;z<=29;z++) for(let x=53;x<=57;x++) {
        const edge=abs(x-55)===2;
        if(z>=-13&&z<=13) {
            const t=abs(z)/13, depth=2+round(10*(1-sqrt(1-t*t)));
            for(let h=1;h<=depth;h++)
                set(x,98-h,z,edge&&h===depth?pale:ashlar(x,98-h,z));
            if(edge) {
                set(x,98,z,trim);
                if(z%7===0) post(x,98,z,true);
                else set(x,99,z,slab);
            }
            if(abs(z)>=12) pier(x,z,97-depth);
        }
        if(!edge) tread(x,98,z,'',x===55?trim:stone);
    }

    // Narrow stepped court below the west arches, built around the old
    // corner sanctuary. The lowest row ends at a breached cloister.
    cloister(-151,-118,-39,-26,60,75,3,0);
    for(let x=-118;x<=-107;x++) for(let z=-39;z<=-30;z++) {
        set(x,75,z,z===-39?pale:ashlar(x,75,z));
        if(empty(x,74,z)) set(x,74,z,trim);
    }
    gable(-112,-39,75,5,10,6);
    shelf(-142,-116,-52,-40,64,2);
    // Leave the eastern three columns free for the full returning flight.
    gable(-134,-51,64,6,12,6,true);
    gable(-123,-49,64,4,10,5);
    for(let x=-149;x<=-106;x+=4) for(let y=56;y<101;y+=4)
        bounce(x,y+noise(x,y,0)%3,-54,0,1,31);

    // The north gate sees the side of the reading room at an oblique angle.
    // Stagger west-facing bays, set back the upper gables and keep the slate
    // slopes continuous behind a light stone rake. The two high bays sit
    // above the nave roof and the outer walk respectively.
    function westGable(face,cz,base,eaves,r,back,overWalk=false) {
        for(let k=-r;k<=r;k++) {
            const z=cz+k, d=abs(k), top=eaves+r-d+1;
            const slope=k<0?'south':'north', tooth=k<0?'north':'south';
            for(let x=face;x<=back;x++) {
                const end=x===face;
                if(!overWalk && x<=21) {
                    set(x,base,z,end||d===r?pale:trim);
                    if(d===r || d===r-1 && x===face+1)
                        for(let y=base+1;y<eaves;y++) set(x,y,z,
                            y===base+2 || y===eaves-2?key:end?pale:ashlar(x,y,z));
                }
                if(end) {
                    set(x,top-1,z,d?stair(tooth,true,'polished_andesite'):key);
                    set(x,top,z,d?stair(slope,false,'polished_andesite'):pale);
                    set(x,top+1,z,d?slab:gold);
                    if(!d) set(x,top+2,z,'lantern');
                    if(d===r) set(x,eaves,z,trim);
                } else {
                    set(x,top-1,z,slate);
                    set(x,top,z,d?stair(slope,false,'deepslate_tile'):dark);
                    if(!d) set(x,top+1,z,'deepslate_tile_slab');
                }
            }
            if(d===r) {
                if(overWalk) for(const x of [face,back]) for(let y=base;y<=eaves;y++) {
                    set(x,y,z,y===base+2?key:pale);
                }
                continue;
            }
            const pane=d===0||d===r-2 && !overWalk;
            const start=overWalk?eaves:base+1;
            for(let y=start;y<top-1;y++) {
                const upper=!d && y>=eaves-1 && y<top-2;
                const lower=pane && !overWalk && y>=base+2 && y<eaves-2;
                if(upper||lower) {
                    // One continuous sash between the stone jambs.
                    set(face+1,y,z,y===top-3 || y===eaves-3 ? starZ : paneZ);
                    if(lower && y===base+2) set(face,y-1,z,stair('east',true,'polished_andesite'));
                    if(face>20 && y===base+2) set(face-1,y,z,'iron_bars[north=true,south=true]');
                } else {
                    if(!overWalk || y>=eaves) set(face+1,y,z,
                        y===eaves-2 || y===base+1?trim:ashlar(face,y,z));
                    if(d===1&&y>=eaves-2 || d===r-1 && y<eaves)
                        set(face,y,z,y===eaves-2?key:pale);
                    if(y===eaves-2 || y===base+1) set(face,y,z,stair('east',true,'polished_andesite'));
                }
            }
            if(!overWalk && d===r-1) {
                set(face,eaves,z,key);
                set(face,eaves+1,z,gold);
                set(face,eaves+2,z,'lantern');
            }
        }
        lamp(face,eaves+r+3,cz,14);
        if(!overWalk) {
            lamp(face,eaves+1,cz-2,12);
            lamp(face,eaves+1,cz+2,12);
        }
    }
    // The lower wing abuts the nave wall at X22. Only the higher dormer
    // runs onto the slate slope, ending before it enters the timber loft.
    westGable(18,-111,45,54,6,21);
    westGable(20,-98,48,56,5,25);
    westGable(20,-85,48,53,6,25);
    westGable(21,-110,60,64,4,24);
    westGable(21,-82,65,70,4,26,true);
    // Lanterns hang under the shoulders of the slate roof, between the lancets.
    // Leave the reveal clear on both sides of the actual panes.
    for(const [x,z,h] of [[18,-113,52],[18,-109,52],[20,-96,54],[20,-87,51]]) {
        set(x-1,h,z,'dark_oak_stairs[half=top,facing=east]');
        set(x-1,h-1,z,'chain');
        set(x-1,h-2,z,'lantern[hanging=true]');
    }
    for(const z of [-111,-110]) {
        for(let x=20;x<=23;x++) for(let y=46;y<=49;y++) set(x,y,z,'air');
    }
    for(const [z,h] of [[-106,53],[-94,55],[-88,51]]) {
        const x=z===-106?18:20;
        for(let y=h;y>h-6;y--) {
            if(y>h-2) set(x,y,z,leaf);
            else set(x,y,z,'vine[east=true]');
        }
    }

    // Fold short flights inside the roof galleries, off the main street.
    // The new western stair crosses the causeway eleven blocks above it.
    function flight(x,z,y,n,dir) {
        const [dx,dz]={north:[0,-1],east:[1,0],south:[0,1],west:[-1,0]}[dir];
        for(let j=1;j<=n;j++) for(let k=-2;k<=2;k++) {
            const a=x+j*dx+k*dz,b=z+j*dz+k*dx,top=y+j;
            if(abs(k)<2) {
                set(a,top-1,b,ashlar(a,top,b));
                tread(a,top,b,dir);
            } else if(empty(a,top,b)) {
                set(a,top,b,trim);
                if(empty(a,top+1,b)) set(a,top+1,b,slab);
                if(j%6===3) lamp(a,top+2,b,13);
            }
        }
    }
    function landing(x0,x1,z0,z1,y) {
        for(let x=x0;x<=x1;x++) for(let z=z0;z<=z1;z++) {
            if(empty(x,y-1,z)) set(x,y-1,z,stone);
            tread(x,y,z,'',x===x0||x===x1?trim:ashlar(x,y,z));
        }
    }
    landing(40,43,-68,-65,64);
    landing(60,61,-65,-63,77);
    flight(62,-63,77,13,'east');
    landing(76,77,-64,-62,90);
    landing(54,56,28,30,98);
    flight(54,29,98,16,'west');
    landing(35,37,24,30,114);
    flight(37,25,114,14,'east');
    landing(52,53,24,26,128);
    landing(-176,-174,-25,-20,116);
    flight(-176,-24,116,10,'west');
    landing(-187,-186,-29,-26,126);
    flight(-138,-53,32,16,'north');
    landing(-139,-133,-72,-70,48);
    flight(-134,-70,48,16,'south');
    landing(-136,-132,-53,-52,64);
    landing(23,27,-106,-106,44);
    landing(27,29,-117,-117,53);
    // Move the end finial to the shoulder of the stair opening.
    for(let h=76;h<=80;h++) set(-118,h,-40,'air');
    post(-120,75,-40,true);
    flight(-117,-50,64,11,'south');
    landing(-118,-116,-38,-37,75);

    // A long, diagonal arcade ties the two hills together above the roof
    // terraces. Both sides follow the same stepped spring line; the angle
    // is shallow enough for adjacent columns to share a five-wide aisle.
    const bays=[37,46,55,65,74,86,95,105,114,125];
    const choirZ=x=>6-floor((x-37)*.21);
    const choirY=x=>114+floor((x-37)*.4);
    for(let i=1;i<bays.length;i++) {
        const a=bays[i-1],b=bays[i],half=(b-a)/2;
        for(let x=a;x<=b;x++) {
            const n=choirZ(x),y=choirY(x);
            const inset=min(x-a,b-x),off=abs(x-a-half);
            const arch=13-round(5*(off/half)**2);
            const step=x>37 && y>choirY(x-1);
            const gap=i===7 && inset>1;
            const crown=gap?2+abs(x-a):16;
            for(let k=0;k<=10;k++) {
                const z=n+k, edge=min(k,10-k);
                if(edge<3) set(x,y,z,edge===0?pale:trim);
                else tread(x,y,z,step?'east':'',k===5?trim:ashlar(x,y,z));
                const depth=2+round(6*(1-sqrt(max(0,1-(off/half)**2))));
                for(let h=1;h<=depth;h++)
                    set(x,y-h,z,edge===0 && (h===1||h===depth)?trim:ashlar(x,y-h,z));
                if(inset<2 && edge<=2) {
                    // The lower cross roads pass under the entire crest.
                    const crossing=x>=52&&x<=58;
                    pier(x,z,y-depth-1,crossing?104:abs(z-2)<7?ground(x,z)+10:0,edge===0);
                }
                if(edge<3) for(let j=1;j<=crown;j++) {
                    if(inset>0 && j<arch && j!==1) continue;
                    if(gap && j>1) continue;
                    const id=j===2||j===9?key:!edge && (!inset || j===arch)?pale:ashlar(x,y+j,z);
                    set(x,y+j,z,id);
                    if(inset && j===arch && off>0)
                        set(x,y+j-1,z,stair(x<a+half?'west':'east',true,'polished_andesite'));
                }
                if(!gap) set(x,y+16,z,edge<=1?pale:stone);
                // Tie the tall rear supports across the old avenue. The
                // crossing at X55 has to keep the lower arch free.
                if(edge<2 && a!==55 && b!==55) {
                    const drop=round(6*(1-sqrt(max(0,1-(off/half)**2))));
                    for(const level of [16,32]) {
                        if(choirY(a)-level<92) continue;
                        for(let j=0;j<=1+drop;j++) {
                            if(!empty(x,y-level-j,z)) continue;
                            set(x,y-level-j,z,j===1+drop?trim:ashlar(x,y-level-j,z));
                        }
                    }
                }
            }
            if(!inset) {
                const rise=2+noise(a,0,x)%3;
                for(let h=1;h<=16+rise;h++)
                    set(x,y+h,n-1,h===3||h===11||h===16+rise?key:h>12?pale:trim);
                set(x,y+17+rise,n-1,gold);
                set(x,y+18+rise,n-1,'lantern');
                lamp(x,y+14,n-2,14);
                lamp(x,y+7,n-2,13);
            } else if(!gap) {
                set(x,y+16,n-1,step?stair('east',false,'polished_andesite'):slab+'[type=top]');
                set(x,y+17,n,slab);
                if(inset===1) set(x,y+15,n-1,stair('south',true,'polished_andesite'));
                if(x%4===0) lamp(x,y+16,n-2,14);
                if(off<1) {
                    lamp(x,y+14,n-2,13);
                    set(x,y+15,n+4,'chain');
                    set(x,y+14,n+4,'chain');
                    set(x,y+13,n+4,'lantern[hanging=true]');
                }
            }
        }
    }
    // Approach is level with the first landing above the south reading room.
    landing(35,37,10,24,114);
    // The stair opening replaces the original west corner post.
    for(let y=118;y<=120;y++) set(35,y,14,'air');
    const summit=choirY(bays.at(-1));
    landing(126,128,-9,-5,summit);
    for(let z=-9;z<=-5;z++) {
        for(let x=126;x<=129;x++) {
            for(let k=1;k<=130-x;k++) set(x,summit-k,z,trim);
        }
        set(129,summit,z,pale);
        if(z===-9||z===-5) post(129,summit,z,true);
        else set(129,summit+1,z,slab);
    }

    for(const [x,y,z,n] of lights) {
        if(empty(x,y,z) && !besideGlass(get,x,y,z)) set(x,y,z,'light[level='+n+']');
    }
    return Array.from(routes.values());
};
