'use strict';
const {pane} = require('./glazing');
module.exports = function valley({set,get,ground,terrain}) {
    const {min,max,abs,hypot,round,floor,sin,cos} = Math;
    const trim='polished_andesite', carved='chiseled_stone_bricks', slab='smooth_stone_slab';
    function noise(x,z,y=0) {
        let h=Math.imul(x,374761393)+Math.imul(z,668265263)+Math.imul(y,1442695);
        h=Math.imul(h ^ (h>>>13),1274126177);
        return ((h ^ (h>>>16))>>>0)/4294967296;
    }
    function brick(x,y,z) {
        const t=noise(x,z,y);
        return t<.11?'cracked_stone_bricks':t<.16?'mossy_stone_bricks':t<.27?'andesite':'stone_bricks';
    }
    function pave(x,y,z) {
        return x%5===0 && z%5===0?carved : (x%5===0 || z%5===0)?trim:brick(x,y,z);
    }
    const clamp=t=>min(1,max(0,t));
    // Warp the rim in broad rock shelves. Fade to the raised outer district.
    for(let z=-270;z<=270;z++) for(let x=-270;x<=270;x++) {
        const r=hypot(x,z);
        if(r>270) continue;
        if(r>=190) { terrain(x,z,32); continue; }
        const rough=sin(z*.16+x*.09)*2+cos(x*.23-z*.03)*3+sin(x*.46+z*.27);
        const rim=hypot((x+40)*1.08,(z+28)*1.01)+rough*1.8;
        const hill=hypot(x+76,z-2)+rough*.45;
        let h=-42+round(rough+cos(x*.08+z*.1)*4)+floor(noise(x,z)*3);
        h=max(h,min(32,round((rim-129)*2.6+rough)));
        if(hill<55) h=max(h,min(31,round(31-(hill-38)*5+rough)));
        if(hypot(x+76,z-2)<=38.8) h=31;
        if(r>165) h=round(h+(32-h)*clamp((r-165)/22));
        terrain(x,z,h);
    }
    // Sculpted streets. A street replaces the local terrain column rather than filling a solid template.
    const lots=[];
    function plaza(x0,x1,z0,z1,y) {
        for(let x=x0;x<=x1;x++) for(let z=z0;z<=z1;z++) {
            const old=ground(x,z)+1;
            if(old!==y && old<191) set(x,old,z,'air');
            terrain(x,z,y-1);
            set(x,y,z,pave(x,y,z));
        }
    }
    function house(x,z,y,w,d,front,seed,floors=2,ruin=false,kind) {
        lots.push({x,z,y,w,d,front,seed,floors,ruin,kind});
    }
    function light(x,y,z) {
        set(x,y+1,z,carved);
        set(x,y+2,z,'lantern');
    }
    function climb(x,z,y,n,dx,dz,r=2) {
        const dir=dx>0?'east':dx<0?'west':dz>0?'south':'north';
        for(let i=0;i<n;i++) for(let j=-r;j<=r;j++) {
            const a=x+dx*i+dz*j,b=z+dz*i+dx*j;
            const h=y+i+1;
            const old=ground(a,b)+1;
            if(old>h && old<191) set(a,old,b,'air');
            terrain(a,b,h-1);
            set(a,h,b,'stone_brick_stairs[facing='+dir+']');
        }
    }
    // Each plinth has its own stair from the street. Allow staggered roof and sill levels
    // even where neighbouring structures share the same underlying terrace.
    function raised(x,z,y,w,d,front,seed,floors,offset=0,ruin=false,kind) {
        if(offset) {
            plaza(x-1,x+w,z-1,z+d,y+offset);
            const [dx,dz]={west:[1,0],east:[-1,0],north:[0,1],south:[0,-1]}[front];
            climb(x+(w-1)/2-dx*((w-1)/2+offset),z+(d-1)/2-dz*((d-1)/2+offset),y,offset,dx,dz);
        }
        house(x,z,y+offset,w,d,front,seed,floors,ruin,kind);
    }
    // The main decks span the basin, with narrow stairs to the lower wards.
    plaza(-60,62,-178,-149,39);
    plaza(4,65,-148,-132,39);
    plaza(20,53,-131,76,32);
    plaza(9,19,-103,-59,32);
    plaza(54,87,-131,74,43);
    plaza(88,124,-121,88,56);
    plaza(125,158,-98,85,69);
    plaza(159,184,-57,57,81);
    plaza(-164,-140,-91,73,32);
    plaza(-187,-165,-58,57,49);
    plaza(-139,-113,-49,-12,32);
    plaza(-142,81,74,104,32);
    plaza(-131,100,105,133,46);
    plaza(-91,82,134,169,61);
    // The low parapet keeps the floating book rooms visible.
    plaza(-8,4,-157,-151,44);
    climb(9,-154,39,5,-1,0,3);
    climb(-13,-154,39,5,1,0,3);
    climb(0,-162,39,5,0,1,3);
    // North landing, raised several blocks above the retaining wall. The
    // original lower lookout still leads into the east-west market street.
    plaza(-12,-4,-162,-158,44);
    plaza(-11,-5,-161,-159,45);
    for(let x=-11;x<=-5;x++) {
        set(x,45,-158,'stone_brick_stairs[facing=north]');
        set(x,45,-162,'stone_brick_stairs[facing=south]');
    }
    climb(-6,-167,39,5,0,1,2);
    for(let z=-162;z<=-158;z++) {
        set(-12,45,z,z%3 ? slab : carved);
        if(z%3===0) set(-12,46,z,'lantern');
        set(-4,45,z,z%4 ? slab : carved);
    }

    // The steps down to the old wall leave the distant roofs visible above the parapet.
    climb(-2,-150,43,1,0,-1,6);
    plaza(-8,4,-149,-149,43);
    climb(31,-125,32,7,0,-1,5);
    for(const z of [-64,2,48]) {
        climb(54,z,32,11,1,0,3);
        climb(88,z,43,13,1,0,3);
        climb(125,z,56,13,1,0,3);
        if(z!==-64) climb(159,z,69,12,1,0,3);
    }
    for(const x of [-102,-76,-21,33,66]) {
        climb(x,105,32,14,0,1,3);
        if (x>=-79) climb(x,134,46,15,0,1,3);
    }
    for(const z of [-35,37]) climb(-165,z,32,17,-1,0,2);
    // North-west: three rows cut into the rock. The lowest row is just above the clouds.
    plaza(-91,-17,-148,-126,27);
    plaza(-72,-17,-125,-98,13);
    plaza(-16,19,-131,-104,13);
    plaza(-16,3,-148,-132,13);
    plaza(-114,-92,-135,-96,27);
    climb(-20,-137,27,12,0,-1,2);
    climb(-49,-126,13,14,0,-1,2);
    house(-90,-147,27,21,17,'south',12,3);
    house(-66,-146,27,13,13,'south',13,2,true);
    house(-44,-145,27,17,17,'south',5,2,true);
    house(-112,-132,27,17,17,'east',3,4);
    house(-113,-111,27,15,15,'east',6,2,true);
    house(-71,-121,13,19,19,'east',9,2);
    house(-51,-116,13,17,13,'north',1,3,false,'cottage');
    house(-11,-123,13,11,17,'north',2,3);
    house(-27,-122,13,15,19,'north',4,1,true);
    house(1,-125,13,17,19,'north',1,1,true);
    // A sliver of the old lower town between the two chasms. The stepped
    // lanes reach these inhabited roofs from the existing northern stair.
    plaza(-48,-34,-97,-84,13);
    plaza(-33,-27,-97,-89,13);
    plaza(-30,-13,-90,-81,20);
    plaza(-41,-26,-83,-72,20);
    climb(-30,-96,13,7,0,1,2);
    house(-46,-95,13,11,9,'north',4,2,true);
    house(-40,-81,20,11,9,'east',7,2);
    house(-25,-89,20,11,9,'west',2,1,true);
    // The library lane narrows over the abyss. Its gables step down towards the bridge.
    plaza(8,19,-58,-35,32);
    plaza(5,19,-34,-11,32);
    raised(10,-56,32,9,15,'east',12,2,1);
    house(6,-33,32,13,17,'north',1,1,true);
    plaza(3,19,12,54,32);
    house(4,13,32,15,23,'east',3,3,true);
    house(7,39,32,11,15,'east',1,2);
    // A broken avenue links the two side districts to the returning stairs.
    plaza(-139,-126,-75,-50,32);
    // The western cliff is cut into by a pair of courts behind the tree.
    raised(-136,-46,32,19,17,'east',5,3,2,true);
    raised(-137,-26,32,17,15,'west',0,4,1);
    raised(-161,-88,32,17,23,'east',3,3,3);
    raised(-158,-57,32,15,19,'east',1,2,0,true);
    raised(-163,-32,32,19,23,'east',2,4,0);
    house(-162,16,32,11,19,'south',2,3);
    raised(-160,45,32,15,23,'north',3,3,2);
    house(-185,-56,49,17,15,'east',0,5);
    house(-185,-30,49,19,21,'east',2,3,true);
    house(-185,9,49,15,23,'east',7,4);
    house(-184,41,49,15,15,'east',5,2,true);
    // A taller, narrow gable frames the upper end of the guild stair.
    raised(11,-148,39,15,13,'west',2,3,4);
    raised(40,-146,39,21,13,'west',0,3,2,true);
    house(-59,-175,39,21,21,'south',0,4);
    house(-36,-174,39,19,15,'south',9,3,true);
    raised(17,-173,39,19,17,'south',3,3,2);
    house(41,-172,39,17,17,'south',2,5);
    // East: broken gables on the lowest path, massive halls higher up. Away from the
    // vista the lanes change direction around the steep climbs and the upper bridge.
    house(35,-121,32,17,17,'west',1,4);
    raised(29,-100,32,23,15,'west',6,3,3,true);
    house(26,-83,32,17,15,'north',2,2,false,'cottage');
    raised(29,-55,32,21,19,'west',4,3,3);
    house(34,-32,32,19,23,'west',1,2,true);
    raised(33,12,32,17,25,'south',6,4,3);
    house(22,52,32,27,19,'west',3,3);
    raised(62,-127,43,23,25,'west',4,4,4);
    house(57,-98,43,21,25,'west',9,3,true);
    raised(68,-59,43,17,17,'west',0,4,1);
    house(61,-39,43,25,27,'south',2,3);
    raised(66,10,43,19,23,'west',5,4,2,true);
    house(58,53,43,23,17,'north',7,3);
    house(93,-116,56,29,21,'west',6,4);
    raised(97,-91,56,23,19,'west',4,4,4);
    house(99,-59,56,19,17,'south',1,3,true);
    raised(94,-34,56,27,23,'west',2,5,2);
    house(91,10,56,21,29,'north',0,5);
    raised(99,56,56,23,25,'west',7,4,3);
    house(127,-96,69,27,23,'west',5,3,true);
    house(137,-58,69,19,19,'north',2,5);
    raised(131,-32,69,25,21,'west',0,4,3);
    house(134,12,69,21,27,'west',7,4);
    raised(129,57,69,25,23,'north',4,5,3);
    house(163,-52,81,17,23,'west',4,5);
    house(161,-26,81,21,17,'west',3,4);
    house(164,10,81,17,27,'west',2,5);
    // A stepped skyline behind the high aqueducts. Cross streets stay open between clusters.
    raised(-137,81,32,25,19,'north',3,4,4);
    house(-107,77,32,23,25,'east',0,3);
    house(-67,81,32,15,21,'north',1,4,true);
    raised(-48,79,32,23,21,'west',2,4,3);
    house(-21,82,32,17,19,'north',6,3);
    raised(3,83,32,25,19,'north',7,3,3);
    house(35,77,32,17,21,'west',4,5);
    house(55,84,32,23,19,'north',5,4,true);
    house(-129,109,46,21,21,'north',2,5);
    house(-98,116,46,17,15,'north',1,3,true);
    house(-72,115,46,19,17,'north',6,4);
    raised(-49,113,46,21,17,'north',3,4,4);
    house(-16,109,46,25,23,'west',0,5);
    house(12,116,46,17,15,'north',9,2,true);
    raised(38,112,46,23,17,'north',2,5,3);
    house(71,107,46,25,25,'west',7,4);
    house(-85,152,61,19,15,'east',4,3);
    house(-63,140,61,29,23,'north',7,5);
    house(-28,150,61,19,17,'north',2,5,true);
    raised(-5,139,61,27,25,'west',1,4,3);
    house(29,151,61,23,17,'north',4,5);
    house(57,150,61,21,19,'north',3,3);
    // Layered buttresses on retaining walls. Strata visible from the lower quarters.
    for(let z=-180;z<=180;z++) for(let x=-180;x<=180;x++) {
        const y=ground(x,z)+1;
        if(y>95 || y<12 || get(x,y,z)==='air') continue;
        let drop=0;
        for(const [dx,dz] of [[0,1],[0,-1],[1,0],[-1,0]]) drop=max(drop,y-1-ground(x+dx,z+dz));
        if(drop<3) continue;
        const rib=(x+z)%6===0;
        for(let h=1;h<=min(drop,28);h++) {
            const band=h%8===0;
            set(x,y-h,z,rib?(band?carved:trim):band?trim:brick(x,y-h,z));
        }
    }
    // Slender arcades and broken bridge corbels. The long floating street has no pillars to the floor.
    const {deck,northDeck}=require('./fragments');
    function bridge(axis,a,b,c,r,span,floating=false) {
        const point=(i,j)=>axis==='x'?[i,c+j]:[c+j,i];
        for(let i=a;i<=b;i++) {
            const k=(i-a)%span, d=min(k,span-k);
            const t=1-2*d/span;
            const depth=1+floor((1-Math.sqrt(1-t*t))*(span/2+1));
            const lift=axis==='x' ? deck : northDeck;
            const h=floating ? lift(i):32;
            const facing=!floating ? '' : lift(i-1)<h ? (axis==='x'?'east':'south') :
                lift(i+1)<h ? (axis==='x'?'west':'north') : '';
            for(let j=-r;j<=r;j++) {
                const [x,z]=point(i,j);
                if(ground(x,z)>31) terrain(x,z,31);
                set(x,h,z,abs(j)===r ? trim : facing ? 'stone_brick_stairs[facing='+facing+']' : pave(x,h,z));
                const pier=!floating && d<=1 && abs(j)<r;
                const bottom=pier?ground(x,z)+1:h-depth;
                for(let y=h-1;y>=bottom;y--) {
                    const cap=y===24 || y===23 || y===3 || y===2;
                    set(x,y,z,cap?carved:abs(j)===r || (pier && abs(j)===r-1)?trim:brick(x,y,z));
                }
                if(abs(j)===r) {
                    if(!k || k===floor(span/2)) light(x,h,z);
                    else set(x,h+1,z,'stone_brick_slab');
                    if(d===0 && floating) set(x,h-depth-1,z,carved);
                }
            }
        }
    }
    bridge('x',-141,-115,2,5,14);
    bridge('x',-37,24,2,5,16);
    bridge('z',41,77,-76,5,15);
    bridge('x',-140,16,-64,3,14,true);
    bridge('z',-67,-37,-76,5,14,true);
    // Two tiers of traffic pass under the gatehouse. Treads descend from
    // the high arcades to the main street and the western cliff respectively.
    for (const west of [false,true]) {
        for(let i=0;i<(west?18:31);i++) {
            const x=west?-147-i:19+i;
            const n=max(0,i-(west?14:10)), h=52-n;
            for(let z=-3;z<=7;z++) {
                const wall=z===-3 || z===7;
                const id='stone_brick_stairs[facing='+(west?'east':'west')+']';
                set(x,h,z,n>0&&!wall?id:brick(x,h,z));
                if(wall) {
                    if(i%8===0) light(x,h,z);
                    else set(x,h+1,z,slab);
                }
                const pier=wall && i%10<=1;
                const depth=(i%10<3 || i%10>=9)?4:2;
                for(let j=h-1;j>=max(33,pier?33:h-depth);j--)
                    set(x,j,z,wall?trim:brick(x,j,z));
                if(i%10===4 && z===2 && h>43) {
                    set(x,h-3,z,'chain');
                    set(x,h-4,z,'lantern[hanging=true]');
                }
            }
        }
    }
    // A broad junction directs players from the lower library to the tower's north door.
    for(let x=-82;x<=-71;x++) for(let z=-67;z<=-58;z++) {
        const h=deck(x);
        set(x,h,z,pave(x,h,z));
        set(x,h+1,z,'air');
        set(x,h+2,z,'air');
        if(z===-67 || (z>=-60 && (x===-82||x===-71))) set(x,h+1,z,slab);
    }
    for(let x=-8;x<=4;x++) {
        if(x===4 || x===-8) light(x,43,-149);
        else set(x,44,-149,x%3===0?'stone_brick_slab':slab);
    }
    for(let z=-148;z<=-132;z++) {
        if(z%6===0) light(4,39,z);
        else set(4,40,z,slab);
    }
    for(let z=-124;z<=-104;z++) if(z%7===0) light(20,32,z); else set(20,33,z,slab);
    for(let z=-103;z<=-68;z++) if(z%7===0) light(9,32,z); else set(9,33,z,slab);
    for(let x=-12;x<=12;x++) {
        const h=abs(x)>8 ? 1 : 13-floor(x*x/12);
        for(let j=h;j<=16;j++) for(let z=-168;z<=-164;z++)
            set(x,39+j,z,j===16?trim:brick(x,j,z));
        if(abs(x)>=9) light(x,55,-165);
        else set(x,56,-165,slab);
    }
    for(const lot of lots) {
        for(let x=lot.x;x<lot.x+lot.w;x++) for(let z=lot.z;z<lot.z+lot.d;z++) {
            if (ground(x,z)!==lot.y-1) throw Error('Unsupported house at '+[x,z,lot.y,ground(x,z)]);
        }
    }
    require('./town')({set,get},lots);
    // The two old stair turrets rise out of the lower quarter. Both are
    // bonded into existing gables and stand below the suspended street.
    for(const [cx,cz,base,height] of [[-35,-75,33,8],[-22,-85,27,4]]) {
        const top=base+height;
        for(let x=-2;x<=2;x++) for(let z=-2;z<=2;z++) {
            const r=max(abs(x),abs(z)), corner=abs(x)+abs(z)===4;
            const a=min(abs(x),abs(z)), face=r===2;
            for(let k=0;k<=height;k++) {
                const win=face && a===0 && k>=2 && k<height;
                const id=!face && k>0 && k<height ? 'air' : win ? pane(x?'east':'north',k===height-1) :
                    k===height||!k ? trim : corner ? (k===1?carved:'smooth_stone'):brick(cx+x,base+k,cz+z);
                set(cx+x,base+k,cz+z,id);
            }
            if(!corner) {
                for(let y=top+1;y<=top+3-r;y++)
                    set(cx+x,y,cz+z,r===2 ? 'deepslate_tile_slab':'deepslate_tiles');
            } else {
                set(cx+x,top+1,cz+z,carved);
                set(cx+x,top+2,cz+z,'lantern');
            }
        }
        set(cx,top+4,cz,carved);
        set(cx,top+5,cz,'gold_block');
        set(cx,top+6,cz,'lightning_rod');
    }
    // The processional stair is framed by a broken planter and a guild pennant.
    const ivy='azalea_leaves[persistent=true]';
    for(const z of [-145,-139]) for(let i=0;i<4;i++) {
        const x=7+i, y=40+i;
        for(let h=40;h<=y;h++) set(x,h,z,brick(x,h,z));
        set(x,y+1,z,i%3 ? slab:carved);
        if(!i || i===3) set(x,y+2,z,i===3?'lantern':ivy);
        if(i>=1 && z===-139) set(x,y,z+1,ivy);
    }
    for(const [x,z,h] of [[10,-137,53],[10,-136,51],[10,-135,48],[9,-136,47],[5,-144,40],[5,-143,40]]) {
        const lo=x>6 ? 44 : 40;
        for(let y=lo;y<=h;y++) {
            set(x,y,z,(y+z)%6===0?'flowering_azalea_leaves[persistent=true]':ivy);
            if(y>lo && (y+x)%4===0) set(x-1,y,z,'vine[east=true]');
        }
    }
    // A small, traversable switchback up to the guild door. The carved rail
    // descends in two courses instead of obstructing the view across the gap.
    for(let x=-6;x<=10;x++) for(let z=-148;z<=-145;z++) {
        const low=x<0, edge=z===-145 || x===-6;
        const h=low ? 43 : x<6 || z<=-147 ? Math.min(46,192+z) : Math.max(43,52-x);
        const up=x>=0 && x<6 && z<=-146;
        const down=x>=6 && x<=8 && z>=-146;
        const id=up?'polished_andesite_stairs[facing=south]':down?'polished_andesite_stairs[facing=west]':pave(x,h,z);
        const base=Math.max(ground(x,z)+1,h-3);
        for(let i=base;i<h;i++) set(x,i,z,i===h-2?trim:brick(x,i,z));
        for(let i=h+1;i<=47;i++) set(x,i,z,'air');
        set(x,h,z,id);
        if(x<0 && edge || z===-145 && x<=5) {
            const pier=x===-6 || x===-2 || x===4;
            set(x,h+1,z,pier?carved:slab);
            if(pier) set(x,h+2,z,slab);
            if(x===-6 && z>-148 || x===-2) {
                let k=h-4;
                while(k>ground(x,z)) {set(x,k,z,k%6===0?trim:brick(x,k,z));k--;}
            }
        }
    }
    for(let z=-148;z<=-146;z++) for(const x of [-1,5]) {
        if(x===5 && z===-146) continue;
        const h=192+z;
        set(x,h,z,trim);
        set(x,h+1,z,z===-146 ? carved:slab);
        if(z===-146) set(x,h+2,z,slab);
    }
    for(let x=1;x<=4;x++) {
        set(x,43,-149,pave(x,43,-149));
        set(x,44,-149,'air');
    }
    set(4,45,-149,'air');
    for(let y=40;y<46;y++) for(const z of [-147,-146]) {
        if(get(6,y,z)==='air') set(6,y,z,brick(6,y,z));
    }
    for(const [x,h,z] of [[-1,44,-148],[5,45,-147],[-5,43,-148]]) {
        set(x,h+1,z,carved);
        set(x,h+2,z,'lantern');
    }
    for(let z=-148;z<=-147;z++) {
        for(let k=45;k<=46;k++) if(get(6,k,z)==='air') set(6,k,z,k===46?carved:trim);
        set(6,47,z,ivy);
        set(6,48,z,z===-147 ? ivy : 'lantern');
    }
    for(let x=-8;x<=-4;x++) {
        const z=-151+Math.floor((x+8)/3);
        if(z===-151 && x>=-6) continue;
        if(z!==-151) set(x,44,z,trim);
        set(x,45,z,x===-8 ? carved : slab);
        if(x===-8) set(x,46,z,slab);
    }
    for(let x=8;x<=12;x++) set(x,52,-145,x===8?'gold_block':'stripped_dark_oak_log[axis=x]');
    set(9,50,-145,'gytrinket:archive_standard');
    set(9,48,-145,'chain');
    for(let h=44;h<=56;h++) {
        set(11,h,-146,h%6===0 ? carved : trim);
        if(h%5!==0) set(10,h,-146,h>=54 || h%3===0 ? ivy : 'vine[east=true]');
    }
    set(10,53,-145,'lantern');
    for(let z=-144;z<=-134;z++) {
        if(z%4===0) set(4,39,z,carved);
        if(z%3===0) for(let h=0;h<4-z%4;h++)
            set(3,39-h,z,h<2 ? ivy : 'vine[east=true]');
    }
    return lots;
};
