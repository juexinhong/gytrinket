'use strict';
const {glass,star} = require('./glazing');

// The last complete cornice is Y172. A narrow stair winds three times round
// the surviving south-east pinnacle, high enough to look down on the canopy.
module.exports = function buildCrown({put,read,step,facade,sides,drop,masonry,brick,trim,carved,
    cap,pale,gold,opal,stoneWall}) {
    const {abs,min,max,round}=Math;
    const base=172, amber=glass;
    function finial(x,z,r,tip,light=true,start=base) {
        for(let y=start+1;y<=tip;y++) {
            const h=y-start, left=tip-y;
            const w=left<3 ? 0 : left<9 ? min(r,1) : left<15 ? min(2,r) : r;
            const belt=h===2 || h===6 || left===13 || left===8 || left===3;
            for(let i=-w;i<=w;i++) for(let j=-w;j<=w;j++) {
                if(abs(i)+abs(j)>w+1) continue;
                const edge=max(abs(i),abs(j))===w;
                const slot=edge && w>=2 && (!i || !j) && h>=8 && left>12;
                const id=left===0 ? (light?gold:carved) : left===2 && light ? opal :
                    left===6 && light && (!i || !j) ? amber : belt ? carved :
                    slot ? (h%6===2?star:amber) :
                    edge ? (!i||!j ? pale : trim) : masonry(x+i,y,z+j);
                put(x+i,y,z+j,id);
            }
        }
    }
    // One intact, deeply recessed arch and three broken elevations. The widths
    // of the breaches are chosen face by face so the silhouette turns with the viewer.
    function ogive(face,d,half,apex,left,right) {
        const wall=facade(face);
        for(const h of [-1,1]) {
            const length=h<0?left:right;
            const top=apex-round(half*1.28);
            for(let u=0;u<=length;u++) {
                const x=h*(half-u), y=apex-round(abs(x)*1.28);
                for(let k=0;k<=3;k++) {
                    for(let j=u===0?base+1:y-1;j<=y+3;j++) {
                        const ornament=j===top-2 || j===base+5;
                        wall(x,d-k,j,ornament && !u ? carved : k===0 || k===3 ?
                            (j===y+3 ? trim : pale) : masonry(x,j,k));
                    }
                    if(u) wall(x,d-k,y-2,x===0 ? gold : step(face+(h<0?3:1),'top'));
                }
                if(u) {
                    wall(x,d+1,y+1,trim);
                    wall(x,d+1,y+2,step(face+(h<0?1:3)));
                    wall(x,d+1,y,step(face+(h<0?3:1),'top'));
                }
            }
            for(let y=base+1;y<=top+2;y++) {
                wall(h*(half+1),d,y,(y===top || y===base+3)?carved:brick);
                wall(h*half,d+1,y,y===top ? gold : trim);
                wall(h*(half-1),d-2,y,y>=top-1||y===base+1 ? carved : stoneWall);
            }
        }
        if(left===half || right===half) {
            wall(0,d+1,apex+2,gold);
            wall(0,d,apex+4,cap);
            drop(wall,0,d-2,apex-1,4);
        }
    }
    ogive(0,20,8,205,8,7);
    ogive(1,20,9,211,2,5);
    ogive(2,18,8,211,4,2);
    ogive(3,20,8,195,1,3);
    // Stagger the front spires in depth as well as height. Seen from the
    // low northern gate, the shorter eastern points break up the balcony rim.
    // The forward pair remains below the highest visible section at 12 chunks.
    for(const [x,z,w,y,lit] of [
        [13,-16,2,196,1],[18,-10,2,218,1],[21,-5,2,210,0],
        [19,2,2,217,0],[16,10,3,229,1],[13,15,2,214,0],
        [12,-8,2,231,1],[8,-4,1,221,1],[16,-1,1,228,0],
        [-4,19,2,217,1],[-11,16,2,212,0],[-17,11,2,205,0],
        [-21,5,1,193,0],[-16,-12,2,189,0],[-11,-19,2,199,1],
        [-13,-15,1,184,1],[-10,-16,1,204,0],[11,-20,1,189,1]
    ]) finial(x,z,w,y,lit);
    // Partial flying arches lash the forward pinnacles to the older masonry.
    for(const [x,z,u,v,h] of [[12,-8,18,-10,200],[8,-4,12,-8,211],
        [12,-8,13,-16,191],[16,-1,12,-8,213],[19,2,16,-1,203],
        [-11,-19,-16,-12,182]]) {
        const n=max(abs(u-x),abs(v-z));
        for(let k=1;k<n;k++) {
            const a=x+round(k*(u-x)/n),b=z+round(k*(v-z)/n);
            const y=h+min(k,n-k);
            for(let j=-1;j<=1;j++) {
                const X=abs(u-x)<abs(v-z) ? a+j:a;
                const Z=abs(u-x)<abs(v-z) ? b:b+j;
                for(let t=0;t<=2;t++) if(read(X,y+t,Z)==='air')
                    put(X,y+t,Z,t===2 ? trim : !t ? pale : masonry(X,y+t,Z));
            }
        }
    }
    for(let i=0;i<4;i++) {
        const wall=facade(i);
        for(let s=-9;s<=9;s++) {
            if(!s || abs(s)===8) continue;
            wall(s,22,base+1,s%4?cap:carved);
            if(s%4===0) wall(s,22,base+2,'lantern');
        }
    }
    // Arcaded lookout, with an open north doorway at the beginning of each turn.
    const cx=6,cz=14;
    const post=(i,s,d,y,id)=>{
        const [dx,dz]=sides[i];
        put(cx+dx*d-dz*s,y,cz+dz*d+dx*s,id);
    };
    for(let i=0;i<4;i++) for(let s=-5;s<=5;s++) for(let y=base+1;y<=232;y++) {
        const t=(y-base-1)%20+1, rib=abs(s)===5 || abs(s)===2;
        const door=i===0 && s>=-4 && s<=-2 && t<=5;
        const slot=!rib && t>=5 && t<18-abs(s)%3;
        post(i,s,5,y,door ? 'air' : rib ?
            (t===3 || t===18 ? carved : pale) : slot ?
            (s===0 && t%5===1 ? star : s===0 ? amber:'air') :
            t===20 ? trim:masonry(s,y,i));
    }
    for(let j=0;j<12;j++) {
        const side=j%4, y=base+j*5;
        for(let s=-2;s<=4;s++) for(let d=3;d<=4;d++) {
            const h=y+min(5,s+3);
            for(let k=1;k<=4;k++) post(side,s,d,h+k,'air');
            post(side,s,d,h-1,trim);
            post(side,s,d,h,s<=2 ? step(side+1) : carved);
            if(s<=2) post(side,s,2,h+1,s===0?opal:trim);
        }
    }
    post(0,-2,2,base+1,carved);
    for(let y=base+1;y<232;y++) for(let i=-1;i<=1;i++) for(let j=-1;j<=1;j++)
        put(cx+i,y,cz+j,abs(i)+abs(j)<2 && y%5===0?opal:brick);
    for(const y of [192,212,232]) {
        // Curved supports between the viewing decks, with a pierced parapet
        // under the lanterns. Leave the central line to the door unobstructed.
        for(const x of [-1,0,1,6,11,12,13]) {
            for(let k=1;k<=6;k++) {
                const reach=5+Math.ceil((k-1)*.72);
                for(let z=reach;z<=9;z++) {
                    const X=x<1 ? min(1,x+k-1) : x>11 ? max(11,x-k+1) : x;
                    if(read(X,y-k,z)!=='air') continue;
                    put(X,y-k,z,z===reach ? step(2,'top') : k===2 ? carved:trim);
                }
            }
        }
        for(let x=-1;x<=13;x++) for(let z=5;z<=8;z++) {
            const edge=x===-1 || z===5 || x===13;
            put(x,y,z,edge?trim:masonry(x,y,z));
            for(let k=1;k<=5;k++) put(x,y+k,z,edge&&k===1 ? cap:'air');
            if(z===5 && x%3===0) put(x,y+1,z,carved);
            if((x===-1 || x===13) && z===5) {
                put(x,y+1,z,carved);
                put(x,y+2,z,'lantern');
            }
        }
        for(let i=0;i<4;i++) for(let s=-5;s<=5;s++) {
            if(i===0 && s>=-4 && s<=-2) continue;
            post(i,s,6,y,trim);
            post(i,s,6,y+1,cap);
        }
        for(let x=2;x<=4;x++) {
            put(x,y,9,trim);
            for(let k=1;k<5;k++) put(x,y+k,9,'air');
        }
    }
    // Landing on the north-west side of the pinnacle.
    for(let x=2;x<=3;x++) for(let z=10;z<=11;z++) {
        put(x,base,z,trim);
        for(let k=1;k<=5;k++) put(x,base+k,z,'air');
    }
    for(let x=2;x<=10;x++) for(let z=10;z<=18;z++) {
        if(x<4 && z<=16) continue;
        put(x,232,z,masonry(x,232,z));
    }
    finial(8,16,4,258,true,232);
    finial(3,18,2,249,false,232);
    finial(11,12,1,242,true,232);
    // Over the breached north lancet the head of the arch keeps its
    // gilded keystone. Short carved corbels light the pale intrados from below.
    for(const sign of [-1,1]) {
        for(let h=173;h<196;h++) {
            put(sign*8,h,-21,h===178 || h===192 ? carved : pale);
            if(h%7===0) {
                put(sign*8,h,-22,star);
                put(sign*8,h-1,-22,step(2,'top'));
                put(sign*8,h+1,-22,step(2));
            }
        }
        for(let a=1;a<=7;a++) {
            const y=205-round(a*1.28);
            put(sign*a,y+1,-21,a===4 ? gold : pale);
            if(a===4 || a===7) put(sign*a,y,-21,opal);
        }
    }
    put(0,205,-21,opal);
    put(0,206,-21,gold);
    // The first stair joins the open terrace. No full-block step at either end.
    for(let s=-4;s<=-3;s++) for(let d=3;d<=5;d++)
        for(let h=0;h<=4;h++) post(0,s,d,base+h,h?'air':trim);
};
