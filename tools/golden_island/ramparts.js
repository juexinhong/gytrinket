'use strict';

// The four curving districts have their own axes. The stair is the centre of
// each precinct, with independently spaced galleries on either side of it.
// [start, stair, end, storeys, hall height, broken upper end (-1/0/+1)]
const districts = [
    // East. The high chapter house and tall cascade on the left of the arrival view.
    [[-139,-113,-91,2,10,-1], [-80,-53,-23,3,15,0], [-21,11,38,4,18,-1],
     [39,67,101,4,24,0], [102,123,140,3,9,1]],
    // South. Descending roofs leave a saddle directly behind the two fragments.
    [[-140,-112,-81,4,16,0], [-80,-59,-34,3,9,1], [-26,-2,21,2,0,1],
     [36,66,88,2,12,-1], [89,111,138,3,15,0]],
    // West. A deep break between the old quays and the upper sanctuary.
    [[-139,-109,-77,3,18,0], [-76,-52,-23,4,12,-1], [-22,7,32,3,16,1],
     [51,74,104,2,0,-1], [105,123,140,2,9,1]],
    // North. A gap in the terraces keeps the outer gate open behind the player.
    [[-137,-106,-75,2,14,-1], [-74,-46,-16,3,12,1],
     [18,41,69,2,9,-1], [76,101,139,3,19,0]]
];
const {abs, min, max, round, floor, ceil, sqrt} = Math;
const directions = ['east','south','west','north'];
const brick = 'stone_bricks', trim = 'polished_andesite', cap = 'chiseled_stone_bricks';
const slab = 'smooth_stone_slab', slate = 'deepslate_tiles', dark = 'polished_deepslate';
const {glass, star, gilded} = require('./glazing');

function hash(x,y,z) {
    let n = Math.imul(x,374761393) ^ Math.imul(y,668265263) ^ Math.imul(z,179424673);
    n = Math.imul(n^(n>>>13),1274126177);
    return (n^(n>>>16))>>>0;
}
function masonry(x,y,z) {
    const n = hash(x,y,z)%100;
    return n<9?'cracked_stone_bricks':n<14?'andesite':n<17?'mossy_stone_bricks':brick;
}
const stair = (side,top=false) => 'stone_brick_stairs[facing='+directions[side%4]+(top?',half=top]':']');

module.exports = function buildRamparts({set, get, ground, terrain, room, district}) {
    // Leave the diagonal valleys between wards open. Corner basilicas form
    // landmarks, with actual octagonal interiors and switchback stairs.
    function basilica(cx,cz,r,levels,crown) {
        const rise = 14, eaves = 32+levels*rise;
        room?.({type:'basilica',x:cx,z:cz,base:32,rx:r,rz:r,eaves,top:eaves+12+crown});
        const put = (a,y,b,id) => set(cx+a,y,cz+b,id);
        for(let x=-r-2;x<=r+2;x++) for(let z=-r-2;z<=r+2;z++) {
            const a = abs(x), b = abs(z), outer = max(a,b), inner = min(a,b);
            const d = max(outer,ceil((a+b)*.71));
            if(d>r+2) continue;
            const diagonal = outer < d;
            const offset = diagonal ? abs(a-b)*.71 : inner;
            const rib = abs(outer-d)<2 && inner>=floor(r*.4)-1;
            const post = rib || offset<=.8;
            if(d<=r+1) {
                terrain(cx+x,cz+z,31);
                put(x,32,z,d===r+1 || (a+b)%7===0?trim:masonry(x,32,z));
            }
            for(let l=0;l<levels;l++) {
                const y0 = 32+l*rise;
                const up = l%2===0?1:-1;
                const stairwell = abs(z-4*up)<=1 && x*up>=3 && x*up<=6;
                if(d<=r && !stairwell)
                    put(x,y0+rise,z,d>=r-1?trim:inner===0?cap:brick);
                if(d<r-1) continue;
                for(let j=1;j<=rise;j++) {
                    const y = y0+j;
                    const gate = l===0 && !diagonal && offset<=3 && j<=11-floor(offset*.92);
                    const window = offset<=3 && j>2 && j<=11-floor(offset*.82);
                    if(gate) continue;
                    if(d===r || d===r-1) {
                        if(window && offset>0) {
                            if(d===r-1) put(x,y,z,j===11-floor(offset*.82)?star:glass);
                            else if(j===3 || j===8) put(x,y,z,dark);
                        } else put(x,y,z, j===2 || j===rise || post ? trim : masonry(x,y,z));
                    } else if(j===rise || (j===rise-1 && d===r+1)) {
                        put(x,y,z,j===rise?trim:brick);
                    } else if(rib && (d===r+1 || j<4 || j>=rise-3)) {
                        put(x,y,z,j===3 || j===rise-3 ? cap : trim);
                    } else if(d===r+1 && j===2) put(x,y,z,slab);
                }
            }
            // The open upper drum has corner piers, a roof ring and twelve ribs.
            if(d<=r+1) {
                if(d>=r-1) {
                    for(let k=1;k<=6;k++) if(rib || k===6 || (k===5 && offset>=2))
                        put(x,eaves+k,z,k===6?trim:masonry(x,k,z));
                    if(!rib) put(x,eaves+1,z,slab);
                }
                const roof = t => ceil(crown*sqrt(max(0,1-(t/(r+1))**2)));
                const top = roof(d), bottom = roof(d+1);
                for(let k=bottom;k<=top;k++)
                    put(x,eaves+7+k,z,offset<.85?trim:rib?dark:slate);
                if(d===r+1 && rib) {
                    for(let k=1;k<=10;k++) put(x,eaves+k,z,k===8?cap:trim);
                    put(x,eaves+11,z,slab);
                }
            }
        }
        for(let l=0;l<levels;l++) {
            const up=l%2===0?1:-1, y=32+l*rise;
            for(let i=0;i<rise;i++) for(let j=-1;j<=1;j++) {
                const x=(i-7)*up, z=4*up+j;
                put(x,y+i+1,z,stair(up===1?0:2));
                if(i) put(x,y+i,z,brick);
            }
            for(const x of [-7,7]) for(const z of [-7,7]) {
                put(x,y+rise-1,z,cap);
                put(x,y+rise-2,z,'lantern[hanging=true]');
            }
        }
        for(let k=1;k<=4;k++) put(0,eaves+7+crown+k,0,k===3?gilded:trim);
        put(0,eaves+12+crown,0,'lightning_rod');
    }
    basilica(164,164,17,5,12);
    basilica(-164,164,15,4,10);
    basilica(-162,-162,14,2,8);

    for(let side=0;side<4;side++) {
        const dx=[1,0,-1,0][side], dz=[0,1,0,-1][side];
        for(const [start,axis,end,floors,hall,broken] of districts[side]) {
            // Arc coordinates u (along the wall) and v (outward). Straighten
            // the central seven columns to keep the full stair width aligned.
            const centre = ceil(sqrt(203**2-axis*axis));
            const origin = u => {
                // Join the straight landing to the arc no faster than a block
                // per column so a diagonal visitor can reach the gallery doors.
                const run = max(0,abs(u-axis)-3);
                return min(centre+run,max(centre-run,ceil(sqrt(203**2-u*u))));
            };
            const put = (u,y,v,id) => {
                const r=origin(u)+v;
                set(dx*r-dz*u,y,dz*r+dx*u,id);
            };
            const support = (u,v,h) => {
                const r=origin(u)+v;
                terrain(dx*r-dz*u,dz*r+dx*u,h);
            };
            const height = 13, stride = 15;
            const summit=32+height*floors;
            // Expose the exact curved footprint to the offline clearance check.
            district?.({side,start,axis,end,dx,dz,origin,base:32,height,stride,floors});
            for(let l=0;l<floors;l++) {
                const y0=32+l*height, v0=l*stride;
                const y1=y0+height;
                const lay=(u,h,v,id)=>put(u,y0+h,v0+v,id);
                for(let i=0;i<stride;i++) for(let j=-3;j<=3;j++) {
                    const h=min(i+1,height), u=axis+j;
                    support(u,v0+i,y0+h-1);
                    lay(u,h,i,abs(j)<3 && i<height?stair(side):trim);
                    if(abs(j)===3 && i<height-1) {
                        if(i===0 || i===6 || i===11) {
                            lay(u,h+1,i,cap);
                            lay(u,h+2,i,'lantern');
                        } else lay(u,h+1,i,slab);
                    }
                }
                for(const sign of [-1,1]) {
                    const width=(sign>0?end-axis:axis-start)-3;
                    const bays=max(1,round(width/([12,10,14,10][(l+side+(sign>0?1:0))%4])));
                    for(let span=0;span<bays;span++) {
                        const left=round(width*span/bays), right=round(width*(span+1)/bays)-1;
                        const seed=hash(axis,span+sign*7,l);
                        const ruin=broken===sign && span===bays-1 && l===floors-1;
                        for(let i=left;i<=right;i++) {
                            const u=axis+sign*(i+4);
                            const inset=min(i-left,right-i), half=(right-left)/2;
                            const offset=abs(i-left-half);
                            const pier=inset===0;
                            const arch=height-2-ceil(4.5*(offset/(half+.1))**2);
                            const intact=!ruin || i<=left+1;
                            const heightLeft=intact?height:ceil((right-i)*.65)+hash(u,l,0)%3;
                            for(let v=0;v<stride;v++) {
                                const fill=v>=12 && intact;
                                support(u,v0+v,fill?y1-1:y0-1);
                                if(!fill) lay(u,0,v,v===0 || v===7?trim:masonry(u,l,v));
                                if(intact && v>=2) lay(u,height,v,v===2?trim:masonry(u,height,v));
                            }
                            for(let j=1;j<heightLeft;j++) {
                                const mat=masonry(u,y0+j,span);
                                const cut=j>=arch;
                                // Deep intrados and paired ribs with stepped capitals.
                                if(pier || cut) {
                                    for(let v=3;v<=5;v++) lay(u,j,v,cut && j===arch?trim:mat);
                                    if(pier) {
                                        lay(u,j,2,j===2 || j===8?cap:trim);
                                        if(j<3 || j===8) lay(u,j,1,j===2?slab:brick);
                                    } else if(j===arch) {
                                        lay(u,j,2,offset<1?cap:trim);
                                        if(offset>=1) lay(u,j-1,3,stair(side+(i-left<half? (sign===1?3:1):(sign===1?1:3)),true));
                                    }
                                }
                                if(inset===1 && (j===1 || j===7)) lay(u,j,3,trim);
                                // Recessed lancets leave a deep air gap before the retaining wall.
                                const lit=(seed%3!==1 || l===floors-1);
                                const window=offset<=1.6 && j>=3 && j<=10-floor(offset);
                                if(window) {
                                    lay(u,j,10,offset===0 && half>=5?trim:!lit?'gray_stained_glass':
                                        j===10-floor(offset)?star:glass);
                                    if(j===3 || j===8) lay(u,j,9,'stone_brick_slab[type=top]');
                                } else {
                                    lay(u,j,10,pier || j===2?trim:mat);
                                    if(pier) lay(u,j,9,j===8?cap:trim);
                                }
                                if(i===width-1 || i===0) {
                                    // Tie off the exposed ends of the vaults.
                                    for(let v=6;v<=11;v++) if(j>=9 || v===11 || (i===width-1 && v===6))
                                        lay(u,j,v,mat);
                                }
                            }
                            if(!intact) {
                                if(heightLeft>0) lay(u,heightLeft,10,'stone_brick_slab');
                                continue;
                            }
                            lay(u,height-1,2,stair(side,true));
                            lay(u,height+1,2,slab);
                            if(pier && i!==left && i<width-1) {
                                lay(u,height+1,2,cap);
                                lay(u,height+2,2,'lantern');
                            }
                            if(offset<.55 && seed%2===0) {
                                lay(u,height-1,7,'chain');
                                lay(u,height-2,7,'lantern[hanging=true]');
                            }
                        }
                    }
                }
            }
            // Raise the summit loggias asymmetrically. A spine of slate vaults
            // and occasional broken pinnacles gives every crest its own profile.
            for(const sign of [-1,1]) {
                const width=(sign>0?end-axis:axis-start)-3;
                if(!hall || broken===sign) continue;
                const v=floors*stride-6;
                const h=sign===1 ? hall : max(7,hall-5);
                const count=max(1,round((width-2)/8));
                const belfry=round((width-1)*max(1,floor(count/2))/count);
                for(let i=0;i<width;i++) {
                    const u=axis+sign*(i+4);
                    const gap=abs((i/(width-1)*count)%1-.5);
                    const pillar=gap>.38;
                    const sill=3+floor(h*.13);
                    const arch=h-2-ceil(4*gap);
                    const cornice=i===0 || i===width-1;
                    for(let t=-4;t<=4;t++) {
                        const edge=abs(t);
                        for(let j=1;j<h;j++) {
                            const y=summit+j;
                            if(cornice && (edge>2 || j>7-floor(edge))) put(u,y,v+t,masonry(u,y,t));
                            else if(edge===3) {
                                if(pillar || j>=arch || j===1) put(u,y,v+t,j===arch || j===sill?trim:masonry(u,y,t));
                                else if(j>=sill && gap<.25) {
                                    const bar=(j-sill===4 && h>=14) || (gap<.05 && h>=11);
                                    put(u,y,v+t,bar?dark:j===arch-1?star:glass);
                                } else put(u,y,v+t,j<sill?masonry(u,y,t):dark);
                            } else if(edge===4 && pillar) put(u,y,v+t,j===sill || j===h-3?cap:trim);
                        }
                        const roof=summit+h+floor(sqrt(16-t*t)*.78);
                        for(let y=summit+h;y<=roof;y++)
                            if(y===roof || cornice || edge>=3 || y===roof-1)
                                put(u,y,v+t,pillar?trim:edge===4?brick:slate);
                        if(edge===4 && pillar) {
                            const n=cornice?6:2+hash(u,v,axis)%3;
                            for(let j=1;j<=n;j++) put(u,roof+j,v+t,j===n?cap:trim);
                            put(u,roof+n+1,v+t,cornice?'lantern':slab);
                        }
                    }
                }
                // A few bells and open lanterns break up the crest, rather than
                // a continuous lit facade around the city.
                if(h>=12 && count>=2 && (sign>0 || floors===4)) {
                    const foot=summit+h+2, rise=6+hash(axis,h,sign)%4;
                    for(let a=-3;a<=3;a++) for(let b=-3;b<=3;b++) {
                        const u=axis+sign*(4+belfry+a), r=max(abs(a),abs(b)), q=min(abs(a),abs(b));
                        for(let j=0;j<=rise;j++) {
                            if(j<2 || j===rise || (r===3 && (q===3 || j+q>=rise+1)))
                                put(u,foot+j,v+b,j===1 || j===rise?trim:q===3?cap:brick);
                            else if(r===0 && j>=rise-3) put(u,foot+j,v+b,j===rise-3?gilded:'chain');
                        }
                        for(let j=0;j<2;j++) put(u,foot+rise+4-r+j,v+b,q===r?trim:slate);
                        if(r===3 && q===3) put(u,foot+rise+3,v+b,'lantern');
                    }
                }
            }
            // Cross-vaulted stone gates mark individual stair landings. Their
            // openings follow the flight, leaving headroom even at the uphill lip.
            for(let l=1;l<=floors;l++) if((l+side+abs(axis))%3===0 || (l===floors && floors===4)) {
                const sill=32+l*height, gate=l*stride-2;
                for(let u=-3;u<=3;u++) for(let t=-1;t<=1;t++) {
                    const post=abs(u)===3;
                    for(let j=1;j<=10;j++) if(post || j>=10-floor(abs(u)*1.35))
                        put(axis+u,sill+j,gate+t, j===3 || j===7 || j===10?trim:brick);
                    if(post && t===0) {
                        put(axis+u,sill+11,gate,cap);
                        put(axis+u,sill+12,gate,'lantern');
                    } else put(axis+u,sill+11,gate+t,slab);
                }
            }
        }
    }
};
