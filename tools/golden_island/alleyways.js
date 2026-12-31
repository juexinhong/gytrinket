'use strict';

const trim='polished_andesite', key='chiseled_stone_bricks', slab='smooth_stone_slab';
const leaves='azalea_leaves[persistent=true]', bloom='flowering_azalea_leaves[persistent=true]';
const {min,max,abs,round,floor,ceil,sqrt}=Math;
const brick=(x,y,z)=>(x*7+y*3+z*13)%11===0?'cracked_stone_bricks':'stone_bricks';

// Inner gallery landings. The end coordinates are the two *outside* faces.
// Nothing is cut into a property, including the courts and missing corners.
// Each row holds [west/east or north/south wall, cross street, deck heights, profile].
// G = covered gallery, R = severed span, A = second arcade below, B = open bridge.
const northSouth = [
    [-103,-98,71,61,61,'B'], [-74,-59,73,61,62,'G'], [-43,-39,80,56,55,'B'],
    [-13,10,69,61,63,'A'], [32,53,74,63,61,'R'],
    [-96,-91,103,74,76,'G'], [-73,-59,110,78,74,'B'], [-43,-34,104,68,70,'R'],
    [-12,10,102,82,80,'G'], [38,56,107,74,77,'A'],
    [-74,-58,144,87,93,'G'], [-40,-32,149,87,90,'B'], [-12,12,141,90,87,'A'],
    [38,57,141,93,96,'R'], [-30,-26,166,99,99,'B'], [-10,10,172,105,105,'G'],
    [-66,-57,-152,47,44,'B'], [-39,-32,-151,44,44,'R'], [-10,16,-157,50,50,'A'],
    [34,45,-155,50,46,'B'], [-42,-30,-175,67,67,'G'],
    [-10,9,-177,67,67,'A'], [31,41,-179,67,61,'R'],
    [99,109,-119,60,60,'B'], [101,116,-91,50,58,'R'],
    [101,115,-60,56,58,'B'], [100,109,-13,50,54,'B'],
    [101,116,18,53,58,'R'], [97,112,45,62,61,'G'], [102,107,74,56,58,'B'],
    [131,152,-82,64,73,'B'], [129,140,-44,74,79,'G'], [131,150,-14,76,79,'B'],
    [128,151,45,79,85,'A'], [131,150,74,70,73,'G']
];
const eastWest = [
    [84,93,-110,71,74,'B'], [77,97,-81,61,72,'R'], [84,99,-49,68,68,'G'],
    [85,94,-26,61,64,'B'], [84,91,22,69,68,'B'], [80,99,60,61,71,'G'],
    [119,127,-84,84,87,'B'], [117,137,-53,74,87,'B'], [120,131,-21,88,90,'G'],
    [111,134,29,86,87,'R'], [121,129,64,83,89,'B'], [155,163,-46,99,99,'B'],
    [155,161,-19,96,99,'G'], [154,164,19,93,99,'B'],
    [-171,-162,24,61,54,'R'], [-170,-160,49,55,52,'B'],
    [-113,-107,92,54,50,'B'], [-85,-67,91,50,50,'A'], [-53,-48,88,50,53,'B'],
    [-26,-21,89,53,50,'B'], [-5,3,95,50,53,'G'], [27,35,89,53,56,'B'],
    [-109,-98,121,70,64,'B'], [-82,-72,124,64,64,'G'], [-54,-49,124,70,68,'B'],
    [-29,-16,120,68,70,'R'], [28,38,121,58,61,'G'], [60,71,118,73,70,'B'],
    [-35,-28,155,85,85,'B'], [-10,-5,158,85,88,'B'], [21,29,154,88,85,'G'],
    [51,57,162,85,82,'B']
];

module.exports = function buildAlleys({set,get,ground},lots) {
    const reserved=new Set(), doors=new Set(), index=(x,z)=>x*1024+z;
    const frontage=require('./frontage'), windows=frontage(get,lots,index);
    for(const {x,z,w,d,front} of lots) {
        for(let a=x;a<x+w;a++) for(let b=z;b<z+d;b++) reserved.add(index(a,b));
        const [dx,dz]={north:[0,-1],east:[1,0],south:[0,1],west:[-1,0]}[front];
        for(let i=1;i<=6;i++) for(let j=-3;j<=3;j++)
            doors.add(index(x+(w-1)/2+dx*((w-1)/2+i)+dz*j,z+(d-1)/2+dz*((d-1)/2+i)+dx*j));
    }
    const eligible=(x,z)=>(x>=45 || x<=-141 || z>=77) && !reserved.has(index(x,z));
    const paving=(x,z)=>eligible(x,z) && !doors.has(index(x,z)) &&
        /^(stone_bricks|cracked_stone_bricks|mossy_stone_bricks|polished_andesite|chiseled_stone_bricks|andesite)$/.test(get(x,ground(x,z)+1,z));
    function passage(alongX,[a,b,c,y0,y1,kind]) {
        const n=b-a-1;
        const X=(i,t)=>alongX?a+i+1:c+t, Z=(i,t)=>alongX?c+t:a+i+1;
        const faces=alongX?['west','east']:['north','south'];
        const center=floor(n/2);
        const h=i=>round(y0+(y1-y0)*i/(n-1));
        const put=(i,y,t,id)=>{
            const x=X(i,t), z=Z(i,t);
            if(eligible(x,z) && y>ground(x,z)+1 && get(x,y,z)==='air') set(x,y,z,id);
        };
        const lamp=(i,y,t)=>{
            const x=X(i,t),z=Z(i,t);
            if(get(x,y-1,z)!=='air') put(i,y,t,'lantern');
        };
        let street=0;
        const pavement=Array(n).fill(0);
        for(let i=0;i<n;i++) for(let t=-2;t<=2;t++) {
            const x=X(i,t),z=Z(i,t);
            if(!eligible(x,z)) return;
            street=max(street,ground(x,z)+1);
            pavement[i]=max(pavement[i],ground(x,z)+1);
        }
        const lower=kind==='A' && min(y0,y1)>=street+16;
        for(let i=0;i<n;i++) {
            const d=min(i,n-1-i), y=h(i);
            const rise=(top,span)=>max(1,round(top*(1-sqrt(max(0,1-(1-2*d/(span-1))**2)))));
            const loss=kind==='R' && abs(i-center)<max(1,n*.14);
            if(loss) continue;
            const broken=kind==='R' && abs(i-center)<max(2,n*.14+1);
            const depth=max(0,min(y-pavement[i]-5,1+rise(min(7,ceil(n/3)),n)));
            const ribs=kind==='G' && (d===0 || i===center && n>9);
            for(let t=-2;t<=2;t++) {
                const x=X(i,t),z=Z(i,t), edge=abs(t)===2;
                if(broken && t>0) continue;
                const foot=ground(x,z)+1;
                const low=frontage.pierFoot(windows.get(index(x,z)),foot+1,y);
                // At a recessed window keep a two-course lintel on both
                // decks. The deep arch shoulders would otherwise meet here.
                const recess=low>foot+1;
                const upperDepth=recess?min(depth,1):depth, lowerDepth=recess?1:1+rise(5,n);
                // Buttresses terminate on pavement only. Suspended corbels
                // keep the full width of every original stair and threshold.
                if(!d && abs(t)<2 && n>=8 && paving(x,z) && !(abs(z-2)<=5 && x<0)) {
                    for(let k=low;k<=y-upperDepth;k++)
                        put(i,k,t,k===low+1 || k===y-upperDepth?key:t===0?brick(x,k,z):trim);
                }
                for(let j=0;j<=upperDepth;j++) {
                    const step=j===0 && !edge && ((i>0 && h(i-1)<y) || (i<n-1 && h(i+1)<y));
                    const id=step?'stone_brick_stairs[facing='+faces[i>0 && h(i-1)<y?1:0]+']':
                        edge && (j===0||j===upperDepth)?trim:brick(x,y-j,z);
                    put(i,y-j,t,id);
                }
                if(lower) {
                    const top=street+10;
                    for(let j=0;j<=lowerDepth;j++) put(i,top-j,t,edge && (!j||j===lowerDepth)?trim:brick(x,top-j,z));
                    if(edge) put(i,top+1,t,d===2?trim:slab);
                    if(edge && d===2) { put(i,top+2,t,key); lamp(i,top+3,t); }
                }
                if(edge && !broken) {
                    if(ribs) {
                        for(let j=1;j<=5;j++) put(i,y+j,t,j===4?key:trim);
                    } else if(d===1 || (i%7===3 && d>=4)) {
                        put(i,y+1,t,key);
                        lamp(i,y+2,t);
                    } else put(i,y+1,t,slab);
                    if(d===2 && (x+z)%3===0) {
                        for(let j=1;j<=3;j++) put(i,y-upperDepth-j,t,leaves);
                    }
                }
                if(kind==='G') {
                    const roof=y+5+(2-abs(t));
                    put(i,roof,t,edge?trim:'deepslate_tiles');
                    put(i,roof-1,t,edge && ribs?key:'dark_oak_planks');
                    if(!t && i===center) {
                        put(i,roof-2,t,'chain');
                        put(i,roof-3,t,'lantern[hanging=true]');
                    }
                }
                if(!t && i===center && n>=6) {
                    const ceiling=lower?street+10-lowerDepth:y-upperDepth;
                    put(i,ceiling-1,t,'chain');
                    put(i,ceiling-2,t,'lantern[hanging=true]');
                }
            }
        }
    }
    for(const span of northSouth) passage(false,span);
    for(const span of eastWest) passage(true,span);

    // Look for broad, level street corners with at least two open blocks
    // outside each garden. All planters stand on the existing stone surface.
    const placed=[];
    for(let x=-181;x<=180;x+=3) for(let z=-124;z<=161;z+=3) {
        if(!eligible(x,z) || abs(z-2)<8 || abs(z+64)<6 ||
            placed.some(([a,b])=>(x-a)**2+(z-b)**2<22**2)) continue;
        const y=ground(x,z)+1;
        let free=true;
        for(let i=-4;i<=4 && free;i++) for(let k=-4;k<=4;k++) {
            if(!paving(x+i,z+k) || ground(x+i,z+k)!==y-1 ||
                get(x+i,y+1,z+k)!=='air') { free=false; break; }
        }
        if(!free) continue;
        const tree=placed.length%3!==1;
        placed.push([x,z]);
        // A paved interior can pass the street test. Reserve its spacing but
        // do not plant beneath a continuous ceiling, including a basilica floor.
        for(let h=2;h<=16;h++) {
            if([0,-3,3].every(dx=>get(x+dx,y+h,z)!=='air')) { free=false; break; }
        }
        if(!free) continue;
        const add=(a,h,b,id)=>{
            if(get(x+a,y+h,z+b)==='air') set(x+a,y+h,z+b,id);
        };
        for(let a=-2;a<=2;a++) for(let b=-2;b<=2;b++) {
            const edge=max(abs(a),abs(b));
            if(abs(a)+abs(b)===4) continue;
            add(a,1,b,edge===2?(!b?trim:slab):'moss_block');
            if(edge<2 && (a||b)) add(a,2,b,a*b?bloom:(a===1?'dandelion':'azure_bluet'));
            if(edge===2 && !b) { add(a,2,b,key); add(a,3,b,'lantern'); }
        }
        if(tree) {
            for(let j=2;j<=7;j++) add(0,j,0,'dark_oak_log');
            for(let a=-3;a<=3;a++) for(let b=-3;b<=3;b++) for(let j=5;j<=9;j++) {
                if(a*a+b*b+2*(j-7)**2<=10+(a*b+z)%3) add(a,j,b,(a+b+j)%4?leaves:bloom);
            }
        } else add(0,2,0,'flowering_azalea');
    }
};
