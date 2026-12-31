'use strict';
const {glass, star, gilded} = require('./glazing');

// Local to the bell tower. Cut the north-west corner around the two old courts.
// The first occupied block of the suspended library lies at local z=-49.
module.exports = function buildPalace({put, read, masonry, step, facade, drop, brick, trim, carved, cap, lamp, stoneWall, pale, opal, room}) {
    const {abs, min, max, floor, round, sqrt} = Math;
    const dark='polished_deepslate', gold='gold_block';
    const smooth='smooth_stone';
    const side=(x,z)=>abs(x)>=abs(z) ? (x>0 ? 1:3) : (z>0 ? 2:0);
    const empty=(x,y,z)=>read(x,y,z)==='air';
    function fill(x,y,z,id) {
        if(empty(x,y,z)) put(x,y,z,id);
    }
    // Distance from the nearest pier line. On the diagonals one longitudinal
    // block spans two units of x-z, so the bay interval is wider.
    function bay(x,z,diagonal,spacing) {
        const u=diagonal ? abs(abs(x)-abs(z)) : min(abs(x),abs(z));
        const w=diagonal ? spacing+4 : spacing;
        const a=u%w;
        return min(a,w-a)/(w/2);
    }
    // Stepped octagonal terrace, spandrels and vaulted outer gallery. The
    // palace is hollow between the arch skins, with a clear central aisle.
    function arcade(r,n,cut,bottom,top,depth,spacing,foundation=false) {
        for(let x=-r;x<=r;x++) for(let z=-n;z<=r;z++) {
            const sx=abs(x), sz=abs(z), sum=sx+sz;
            const west=x<0 && z<-10 ? 39 : 60;
            const inset=min(r-sx,west+x,(z<0?n:r)-sz,cut-sum);
            if(inset<0) continue;
            const along=max(sx,sz), cross=min(sx,sz);
            if(along<depth && sum<depth*1.4) continue;
            const diagonal=inset===cut-sum;
            const ratio=bay(x,z,diagonal,spacing);
            const northGate=z<=-35 && sx<=12;
            const passage=cross<=5 && (bottom===32 || bottom===52);
            const pier=ratio>.71;
            const height=top-bottom;
            const cornice=inset===0 || inset===1;
            const omit=northGate && bottom===32;
            if(!omit) {
                const course=inset===0 ? trim : inset===1 ? smooth :
                    (sx+sz)%9===0 ? carved : masonry(x,top,z);
                if(foundation || top===32) fill(x,top,z,course);
                else put(x,top,z,course);
            }
            if(inset>4 || omit || (along<depth+3 && !foundation)) continue;
            const dropHeight=1+round((1-sqrt(max(0,1-ratio*ratio)))*min(10,height*.65));
            const rib=diagonal ? inset<4 : inset<3;
            for(let y=bottom+1;y<top;y++) {
                if(passage && y<=bottom+7) continue;
                const foot=y-bottom, head=top-y;
                const solid=(pier && rib) || head<=dropHeight && inset<=3 ||
                    foot<=2 && rib && (!passage && foundation);
                if(!solid) continue;
                const capital=pier && (foot===2 || head===3);
                const block=capital ? carved : head===1 ? trim :
                    pier && inset===0 && !diagonal ? smooth : masonry(x,y,z);
                fill(x,y,z,block);
            }
            if(rib && !pier && !passage && !foundation && ratio>.39 && ratio<.69) {
                for(let y=bottom+1;y<top-dropHeight;y++) {
                    if(inset===2) fill(x,y,z,y===top-dropHeight-1 ? star : glass);
                }
            }
            if(inset===0 && !diagonal && !passage && !foundation) {
                const dir=side(x,z), u=dir===1?1:dir===3?-1:0, v=dir===2?1:dir===0?-1:0;
                const X=x+u,Z=z+v;
                if(pier) {
                    put(X,bottom+1,Z,carved);
                    for(let y=bottom+2;y<top;y++) put(X,y,Z,y===top-2 ? trim : stoneWall);
                    put(X,top,Z,trim);
                    put(X,top+1,Z,cap);
                    if(cross%spacing===floor(spacing/2)) {
                        put(x,top+1,z,carved);
                        put(x,top+2,z,'lantern');
                    }
                } else {
                    put(X,top,Z,cap+'[type=top]');
                    if(ratio>.4) put(X,top-1,Z,step(dir+2,'top'));
                }
            }
            if(!foundation && !passage && inset===0 && !pier) fill(x,top+1,z,cap);
            if(foundation && pier && cornice && bottom===0) {
                put(x,0,z,dark);
                put(x,1,z,carved);
            }
        }
    }
    // A continuous undercroft, a forty-block high temple and a pair of
    // receding balconies below the nave. The lowest vaults disappear in cloud.
    arcade(61,46,86,-16,0,36,12,true);
    arcade(61,46,86,0,16,36,12,true);
    arcade(61,46,86,16,32,31,12,true);
    arcade(61,46,86,32,52,35,10);
    arcade(53,41,75,52,72,32,9);
    arcade(44,37,62,72,92,30,9);
    arcade(36,32,51,92,106,27,8);

    function loggia(cx,cz,base,hx,hz,height,broken) {
        const top=base+height;
        room?.({type:'loggia',x:cx-76,z:cz+2,base,rx:hx,rz:hz,eaves:top,top:top+(broken?2:min(hx,hz)+1)});
        for(let x=-hx;x<=hx;x++) for(let z=-hz;z<=hz;z++) {
            const X=cx+x,Z=cz+z, ax=abs(x),az=abs(z);
            const edge=ax===hx || az===hz;
            const corner=ax===hx && az===hz;
            const u=ax===hx ? az : ax;
            const w=ax===hx ? hz : hx;
            const pier=corner || u===0;
            fill(X,base,Z,edge ? trim : masonry(X,base,Z));
            // Break the upper corner, keeping the terrace beneath it intact.
            if(broken && x<-hx+2 && z>hz-2) continue;
            if (corner) {
                let k=base-1;
                while(k>=32 && empty(X,k,Z)) { put(X,k,Z,k%9===0 ? carved : trim); k--; }
            }
            if(edge) {
                const t=min(u,w-u);
                for(let y=base+1;y<top;y++) {
                    if(!pier && y<top-3+t) continue;
                    const end=min(y-base,top-y);
                    put(X,y,Z,end===1 ? carved : end===2 ? trim :
                        corner ? masonry(X,y,Z) : stoneWall);
                }
                put(X,top,Z,trim);
                if(corner) {
                    put(X,top+1,Z,carved);
                    put(X,top+2,Z,'lantern');
                } else if(!broken || u<2) put(X,top+1,Z,cap);
                if(!pier && t===1 && !broken) {
                    put(X,base+1,Z,carved);
                    put(X,base+2,Z,'lantern');
                }
            } else if(!broken || x>=0) {
                put(X,top,Z,abs(x)+abs(z)===1 ? glass : masonry(X,top,Z));
            }
        }
        if(!broken) {
            const h=min(hx,hz);
            for(let k=1;k<=h;k++) for(let x=k-hx;x<=hx-k;x++) for(let z=k-hz;z<=hz-k;z++) {
                const ridge=abs(x)===hx-k || abs(z)===hz-k;
                put(cx+x,top+k,cz+z,k===h && x===0 && z===0 ? gold :
                    ridge ? (abs(x)===hx-k && abs(z)===hz-k?trim:'deepslate_tile_slab') : dark);
            }
            put(cx,top+h+1,cz,'lantern');
            for(let k=1;k<=3;k++) put(cx,top-k,cz,'chain');
            put(cx,top-4,cz,'lantern[hanging=true]');
        }
    }
    // Unequal rooflines lead up to the fluted tower. Keep a gap above
    // each viaduct, so one can see the golden roots pass behind the arch.
    loggia(53,-21,52,5,6,16,false);
    loggia(39,-34,52,5,5,10,true);
    loggia(-34,-34,52,4,5,11,false);
    loggia(-59,23,52,5,5,18,false);
    loggia(27,50,52,6,5,14,false);
    loggia(-17,54,52,4,5,9,true);
    loggia(52,17,72,6,6,19,false);
    loggia(-41,14,72,6,5,14,true);
    loggia(14,53,72,4,5,11,false);
    // The northern pair flank the bends in the high road. The upper pair
    // sit past the tower buttresses instead of straddling their intersections.
    loggia(43,-9,92,5,5,17,false);
    loggia(-34,-28,92,4,4,10,true);
    loggia(-26,33,92,5,5,21,false);
    loggia(29,20,106,4,4,14,false);
    loggia(-30,19,106,4,5,12,true);

    // North portal. Twenty-nine blocks of clear height at the keystone,
    // three stepped archivolts and a pair of golden lancets on either side.
    for(let x=-13;x<=13;x++) for(let d=34;d<=46;d++) {
        const a=abs(x), z=-d;
        const opening=d>=43 ? 7+(d===46?1:0) : 6;
        const spring=62-a-round((46-d)/3);
        for(let y=33;y<=66;y++) {
            if(a<=opening && y<spring) {
                put(x,y,z,'air');
                continue;
            }
            if((a>=opening+1 || y>=spring) && (d>=43 || d===38 || a===13 || y===66)) {
                const rib=d===46 || d===44 || d===38;
                const id=rib && (a===opening+1 || y===spring || y===66) ? pale :
                    a===10 && d>=43 && y>=37 && y<=56 ?
                        (d===45 ? y%8===0 ? star : glass : 'air') :
                    y===34 || y===64 ? trim : masonry(x,y,z);
                put(x,y,z,id);
            }
        }
        if (d===46) {
            if(a===9 || a===11 || a===13) {
                for(let y=33;y<=68;y++) put(x,y,-47,
                    y===35 || y===60 || y===66 ? carved : y>62 ? trim : pale);
                put(x,69,-47,'lantern');
            }
            if(a<9) {
                put(x,spring,-47,trim);
                put(x,spring-1,-47,!x?gold:step(x<0?3:1,'top'));
            }
            if(a===8 || a===12) {
                put(x,36,-47,trim);
                put(x,37,-47,'lantern');
                put(x,58,-47,opal);
            }
        }
        if(d===38 && (a===5 || a===3)) drop(facade(0),x,d,spring,6);
        if(d===46 || a===13) put(x,67,z,cap);
    }
    // The lower door carries three narrow lights over a high, open passage.
    // The tracery follows the arch without interrupting the road.
    function lowerWindows() {
        const wall=facade(0);
        for(let x=-6;x<=6;x++) {
            const a=abs(x), peak=59-a;
            for(let y=42+Math.max(0,4-a);y<=peak;y++) {
                const rib=a===2||a===6, top=y>=peak-1, sill=y===42+Math.max(0,4-a);
                wall(x,41,y,rib || sill ? trim : top ? carved : 'air');
                wall(x,42,y,rib ? (y%7===0?gold:stoneWall) :
                    top||sill ? pale : y===peak-2 || y===49 ? star : glass);
            }
            // A steel chain and the two jambs tie the upper lights to the vault.
            if(a===0 || a===4) for(let y=peak+1;y<=peak+4;y++) wall(x,41,y,'chain');
            if(a===6) for(let y=42;y<=53;y++) wall(x,40,y,trim);
            if(a<=3 || a===5) for(let d=31;d<46;d++) {
                const edge=a===3 || a===5;
                wall(x,d,32,edge ? (d%9===0 ? lamp : gold) :
                    a===0 && d%5===0 ? carved : dark);
            }
        }
        for(const s of [-1,1]) for(const d of [29,37,45]) {
            wall(5*s,d,33,carved);
            wall(5*s,d,34,trim);
            wall(5*s,d,35,gilded);
            wall(5*s,d,36,trim);
            wall(5*s,d,37,cap);
        }
        drop(wall,0,30,52,6);
        drop(wall,0,33,52,8);
    }

    // The north doors previously opened onto a solid bank of cloud. Carry
    // the stone paving onto a corbelled lookout with a chamfered parapet.
    function lowerLookout() {
        const wall=facade(0);
        for(let d=47;d<=53;d++) {
            const radius=8-max(0,d-50);
            for(let s=-radius;s<=radius;s++) {
                const a=abs(s), edge=d===53 || a===radius;
                const bracket=(a===4 || a===0) && d<53;
                const depth=1+floor((53-d)*(bracket ? 1.2 : .55));
                for(let j=1;j<=depth;j++) wall(s,d,32-j,j===depth?trim:masonry(s,32-j,d));
                wall(s,d,32,edge ? pale : a===3 ? gold : a===0 && d%3===0 ? carved : masonry(s,32,d));
                if(!edge) continue;
                const upright=(d===53 && (a===5||a===0)) || d===50 || d===47;
                const rail=d===53 ? 'stone_brick_wall[east=low,west=low,up=false]' :
                    d<50 ? 'stone_brick_wall[north=low,south=low,up=false]' : trim;
                wall(s,d,33,upright ? carved : rail);
                if(upright) wall(s,d,34,d===47?cap:'lantern');
            }
        }
    }

    // Split the public stair at the north gate. The first flight crosses the
    // facade and the second turns south into the library's outer courtyard.
    function stairway(sign,inward) {
        function tread(d,y,z,dir,edge) {
            const x=d*sign;
            for(let k=1;k<=6;k++) put(x,y+k,z,'air');
            if(read(x,y+7,z)===cap) put(x,y+7,z,'air');
            put(x,y,z,edge ? trim : dir<0 ? masonry(x,y,z) : step(dir));
            put(x,y-1,z,edge ? trim : brick);
            if(edge) {
                put(x,y+1,z,y%4===0 ? carved : cap);
                if(y%4===0 && dir>=0) put(x,y+2,z,'lantern');
            }
        }
        for(let d=5;d<=25;d++) for(let z=-41;z<=-37;z++) {
            const y=32+min(12,max(0,d-8));
            const dir=d>8 && d<=20 ? inward+2 : -1;
            const edge=(z===-41 && d>=9) || (z===-37 && d>=9 && d<=20);
            if(d<=8 && (z===-41 || z>=-38)) continue;
            tread(d,y,z,dir,edge);
            if(y>32 && edge) {
                for(let h=33;h<y-1;h++) put(sign*d,h,z,h%6===0 ? trim : masonry(d,h,z));
            }
        }
        for(let d=21;d<=25;d++) for(let z=-36;z<=-26;z++) {
            const y=min(52,81+z);
            tread(d,y,z,y===52 && z>-29 ? -1 : 2,(d===21 || d===25) && z<=-29);
        }
        // A transverse vault leads from the forecourt to the main stair.
        for(let z=-28;z<=-25;z++) for(let d=16;d<=21;d++) {
            tread(d,52,z,-1,false);
        }
        for(let z=-25;z<=-8;z++) for(let d=15;d<=18;d++) {
            tread(d,52,z,-1,false);
        }
    }
    function belvedere(sign,d,y,h) {
        // A vaulted crossing marks a level landing, never a staircase.
        for(let a=-2;a<=2;a++) for(let z=-5;z<=5;z++) {
            const X=sign*(d+a), edge=abs(z)===5;
            if(edge) {
                for(let k=1;k<h;k++) {
                    const id=abs(a)===2 ? (k===2 || k===h-2 ? carved : trim)
                        : k>=h-2 ? brick : k===1 ? trim : k===2 ? 'lantern' : 'air';
                    put(X,y+k,z,id);
                }
            }
            if(abs(a)===2 && !edge) {
                for(let k=h-abs(z);k<h;k++) put(X,y+k,z,k===h-abs(z) ?
                    step(z>0 ? 2 : 0,'top') : masonry(X,y+k,z));
            }
            put(X,y+h,z,edge || abs(a)===2 ? trim : masonry(X,y+h,z));
            if(edge && abs(a)===2) {
                put(X,y+h+1,z,carved);
                put(X,y+h+2,z,'lantern');
            } else if(edge || abs(a)===2) put(X,y+h+1,z,cap);
        }
        for(let k=1;k<=2;k++) put(sign*d,y+h-k,0,'chain');
        put(sign*d,y+h-3,0,'lantern[hanging=true]');
        for(let a=-1;a<=1;a++) for(let z=-4;z<=4;z++) {
            const ridge=abs(a)===0 && abs(z)<=3;
            put(sign*(d+a),y+h+1,z,ridge ? dark : 'deepslate_tile_slab');
        }
        for(const s of [-1,1]) {
            put(sign*d,y+h+2,s*3,gold);
            put(sign*d,y+h+3,s*3,'lantern');
        }
    }
    // The first two spans out of each gallery retain their carved screens.
    // All other spans are open to the sky between the small bridge towers.
    function screen(sign,end) {
        const crown=sign===1?72:68;
        for(const z of [-5,5]) {
            for(let d=38;d<=end;d++) {
                const x=sign*d, r=(d-38)%7, k=min(r,7-r);
                const top=crown+floor((end-d)/7);
                if(k===0) {
                    for(let y=60;y<=top;y++) {
                        if(y<66 && !empty(x,y,z)) continue;
                        put(x,y,z,y===top-2 ? carved : y===top-3 ? lamp : trim);
                    }
                    put(x,top+1,z,carved);
                    put(x,top+2,z,'lantern');
                } else {
                    for(let y=top-4+k;y<=top;y++) {
                        const dir=(r<=3)===(sign===1) ? 3 : 1;
                        put(x,y,z,y===top-4+k ? step(dir,'top') : masonry(x,y,z));
                    }
                    put(x,top+1,z,cap);
                }
            }
        }
    }
    // Stairways and bridge apertures must take priority over the gnarled roots.
    return function finishBridges() {
        for(const sign of [-1,1]) {
            const inward=sign===1 ? 3 : 1;
            const end=sign===1 ? 94 : 70;
            const piers=sign===1 ? [42,55,68,81,94] : [42,56,70];
            const descents=sign===1 ? [47,60,73,86] : [44,51,58,65];
            const stairs=new Set(descents.flatMap(n=>[n,n+1,n+2]));
            stairway(sign,inward);
            let y=64;
            for(let d=32;d<=end;d++) {
                const x=sign*d;
                const dist=min(...piers.map(p=>abs(p-d)));
                const span=sign===1 ? 13 : 14;
                const t=max(0,1-dist*2/span);
                const depth=2+floor((1-sqrt(1-t*t))*14+t*2);
                for(let z=-5;z<=5;z++) {
                    const edge=abs(z)===5;
                    const deck=stairs.has(d) ? step(inward) : abs(z)===4 ? trim :
                        dist===0 ? carved : masonry(x,y,z);
                    put(x,y,z,edge ? trim : deck);
                    for(let k=1;k<=6;k++) put(x,y+k,z,'air');
                    if(edge) {
                        if(dist<2) {
                            put(x,y+1,z,carved);
                            if(!dist) {
                                put(x,y+2,z,gold);
                                put(x,y+3,z,'lantern');
                            }
                        } else put(x,y+1,z,cap);
                    }
                    const foot=edge && dist<=1 ? 32 : y-depth;
                    for(let h=max(40,foot);h<y;h++) {
                        put(x,h,z,h===y-1 || h===foot ? trim : masonry(x,h,z));
                    }
                    if(edge && dist<=1) {
                        for(let h=32;h<y;h++) {
                            put(x,h,z,h%9===0 ? carved : h%9===1 ? trim : masonry(x,h,z));
                            put(x,h,z+Math.sign(z),h%9===0 ? trim : stoneWall);
                        }
                        if(!dist) {
                            put(x,y-5,z+Math.sign(z),gilded);
                        }
                    } else if(edge && dist===2) {
                        put(x,y-depth-1,z,step(d>piers.find(p=>abs(d-p)===2)?inward:inward+2,'top'));
                    }
                }
                if(stairs.has(d)) y--;
            }
            screen(sign,52);
            if(sign>0) {
                belvedere(sign,55,61,12);
                belvedere(sign,81,55,9);
            } else {
                belvedere(sign,56,58,11);
            }
            // From the tower library climb twelve single steps to the viaduct.
            for(let d=10;d<=31;d++) for(let z=-4;z<=4;z++) {
                const x=sign*d, top=52+max(0,d-19);
                for(let h=1;h<=6;h++) put(x,top+h,z,'air');
                put(x,top,z,d<20 ? masonry(x,52,z) : step(inward+2));
                if(d>=20) {
                    put(x,top-1,z,trim);
                    if(abs(z)===4) put(x,top+1,z,d%4===0 ? carved : stoneWall);
                }
            }
            // A final doorway cut provides seven full blocks of clearance for
            // the original streets under the palace and the new bridges.
            for(let d=16;d<=end;d++) for(let s=-4;s<=4;s++) {
                for(let h=33;h<=39;h++) {
                    put(sign*d,h,s,'air');
                    if(d<=(sign>0 ? 62 : 47)) put(s,h,sign*d,'air');
                }
                if(d<=62) fill(sign*d,32,s,masonry(d,32,s));
                if(d<=(sign>0 ? 62 : 47)) fill(s,32,sign*d,masonry(d,32,s));
            }
            // Short chains of lights mark the underside of alternate spans.
            for(let j=1;j<piers.length;j++) {
                const x=sign*round((piers[j-1]+piers[j])/2);
                for(const z of [-3,3]) {
                    let y=40;
                    while(y<63 && empty(x,y,z)) y++;
                    if(y<44 || empty(x,y,z)) continue;
                    put(x,y-1,z,'chain');
                    put(x,y-2,z,'chain');
                    put(x,y-3,z,'lantern[hanging=true]');
                }
            }
        }
        lowerWindows();
        lowerLookout();
    };
};
