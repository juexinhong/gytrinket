'use strict';
const {star} = require('./glazing');

// Knots describe the centre of each limb. Smaller, lighter strands braid
// around the main roots rather than filling a conical trunk over the tower.
module.exports = function tree({put,read,hash,opal}) {
    const {abs,round,max,min,hypot,cos,sin,ceil}=Math;
    const leaves='gytrinket:golden_leaves', dark='dark_oak_wood';
    const grain='stripped_spruce_wood', rim='stripped_oak_wood';
    // Sample a Catmull–Rom branch through hand-set (x,y,z,radius) knots.
    // The radius shrinks to a single voxel at the tips.
    function limb(points, wood='spruce_wood') {
        let last=points[0].map(round);
        for(let i=1;i<points.length;i++) {
            const a=points[i-1], b=points[i], p=points[i-2] || a, q=points[i+1] || b;
            const n=max(1,Math.ceil(hypot(b[0]-a[0],b[1]-a[1],b[2]-a[2])*3));
            const axis=abs(b[1]-a[1])>=max(abs(b[0]-a[0]),abs(b[2]-a[2])) ? 'y'
                : abs(b[0]-a[0])>=abs(b[2]-a[2]) ? 'x' : 'z';
            const id=wood===leaves ? leaves : wood+'[axis='+axis+']';
            for(let k=0;k<=n;k++) {
                const t=k/n;
                const [x,y,z,r]=a.map((v,j)=>v+.5*t*(b[j]-p[j]+t*(2*p[j]-5*v+4*b[j]-q[j]
                    +t*(3*(v-b[j])+q[j]-p[j]))));
                if(r<.9) {
                    // Join a diagonal twig to its preceding block by a face.
                    put(round(x),last[1],last[2],id);
                    put(round(x),round(y),last[2],id);
                    put(round(x),round(y),round(z),id);
                }
                last=[round(x),round(y),round(z)];
                if(r<.82) continue;
                for(let u=round(x-r);u<=x+r;u++)
                    for(let v=round(y-r);v<=y+r;v++)
                        for(let w=round(z-r);w<=z+r;w++) {
                            if(v<0 || (w< -47 && v<90) || (u< -38 && w< -11 && v<68) || hypot(u-x,v-y,w-z)>=r) continue;
                            put(u,v,w,id);
                        }
            }
        }
    }

    function trunk(path,seed,material=dark) {
        // Broad buttress roots weather to a fine cable at the outer crown.
        path=path.map(([x,y,z,r])=>[x,y,z,max(.58,r*(1-.27*min(1,max(0,(y-42)/70))))]);
        limb(path,material);
        for(let j=0;j<4;j++) {
            const strand=path.map(([x,y,z,r],i)=>{
                const rot=i*.61+seed+j*1.39;
                const m=path[max(i-1,0)],n=path[min(i+1,path.length-1)];
                const a=Math.atan2(n[1]-m[1],n[0]-m[0]);
                const ratio=(j===2?.98:.88)*r;
                return [x+ratio*cos(rot)*sin(a),y-ratio*cos(rot)*cos(a),z+ratio*sin(rot),
                    max(.57,r*(j===2?.16:.31))];
            });
            limb(strand,j===2 ? rim : j===1 || j===3 ? grain : 'spruce_wood');
        }
    }
    trunk([[66,6,-13,1],[60,32,-21,2.8],[56,49,-27,3.4],[50,66,-29,3.3],
        [42,74,-35,4.3],[36,78,-37,4.8],[29,85,-36,4.4],[25,97,-29,4.4],
        [21,106,-26,4.9],[14,114,-30,4.5],[4,118,-31,4.3],[-4,125,-28,4],
        [-8,136,-26,3.9],[-16,144,-21,4.65],[-19,151,-16,4.6],[-18,160,-17,4.1],
        [-16,166,-20,3.7],[-18,170,-23,3.55],[-23,170,-29,3.28],[-29,168,-34,2.45],
        [-35,160,-38,1.87],[-44,155,-46,1.32],[-50,149,-51,.7]],.5);
    trunk([[-37,4,-32,1],[-36,26,-35,2.4],[-31,45,-39,3.6],[-25,54,-43,3.8],
        [-18,68,-43,3.5],[-19,76,-37,3.4],[-23,85,-34,3.7],[-26,91,-27,4.3],
        [-27,102,-20,4.5],[-24,119,-19,3.3],[-18,128,-21,3.4],[-15,139,-20,4.2],
        [-18,145,-18,4.9],[-23,152,-12,5.5]],2.5);
    trunk([[25,2,57,1.2],[27,33,54,3],[31,53,44,3.8],[21,68,43,4.2],[13,79,44,4.1],
        [-2,86,42,4.3],[-11,107,34,5.1],[-20,116,23,4.8],[-23,125,16,4.4],
        [-24,137,9,5],[-24,143,1,4.9],[-23,153,-13,5]],3.4);
    trunk([[-53,11,30,1.4],[-49,37,35,3],[-48,60,26,3.6],[-39,76,20,3.2],
        [-33,87,22,3.7],[-25,99,25,2.9],[-19,110,25,4],[-19,118,21,4]],.4);
    trunk([[-62,47,-7,.83],[-51,54,-9,2],[-40,72,-11,2.7],[-33,79,-14,3.4],
        [-30,82,-21,3.6],[-24,93,-27,3]],2);
    trunk([[62,27,13,1.4],[59,45,18,2.6],[51,61,21,3.1],[42,65,25,3.3],
        [40,84,19,3.8],[36,96,8,3.7],[29,106,-6,3.2],[23,111,-21,3.7],
        [15,114,-30,3.6]],.6);
    // Fine roots reach over the arcade cornices and disappear down the cliff.
    for(const p of [
        [[64,18,-17,1],[58,34,-27,1.7],[50,46,-32,2],[46,60,-36,2.5],[37,76,-37,2.4]],
        [[25,4,-42,1],[21,25,-43,2.1],[23,46,-45,2.4],[28,57,-43,2.6],[29,77,-37,2],[25,96,-31,2.7]],
        [[-15,16,-45,1.1],[-19,45,-45,1.8],[-19,54,-41,2.4],[-17,69,-41,2.3]],
        [[-37,24,-16,1],[-36,44,-26,2],[-37,64,-24,2],[-35,76,-21,3],[-30,82,-20,3]],
        [[46,8,36,.8],[48,25,31,2],[47,55,30,2.5],[41,65,25,2.8]],
        [[-12,13,58,.8],[-24,42,58,2.4],[-39,62,38,2.7],[-39,78,20,2.2]],
        [[15,70,-38,1.2],[14,82,-37,2],[20,90,-35,2.1],[22,107,-30,2.7]],
        [[8,90,-38,1],[11,104,-33,1.9],[4,116,-30,2.5]]
    ]) limb(p,grain);

    // The long upper arm curls up, forks twice, dips at the outer fork
    // and rises again. Beneath it a shorter arm grows back towards the gorge.
    trunk([[-23,170,-29,2.15],[-28,174,-31,2.2],[-34,173,-32,1.6],[-38,172,-38,1.1],[-40,169,-40,0.71]],1.2,'spruce_wood');
    limb([[-29,173,-32,1.3],[-31,179,-32,1.05],[-28,183,-31,0.63]],grain);
    limb([[-37,172,-37,1],[-39,177,-39,0.7]]);
    limb([[-35,160,-38,1.6],[-42,164,-43,1.25],[-47,159,-47,0.72]],grain);
    limb([[-44,155,-46,1.3],[-48,155,-49,1.08],[-52,149,-52,0.7],[-56,146,-55,0.63]]);
    limb([[-43,156,-45,0.9],[-47,151,-46,0.76],[-50,148,-49,0.62]],grain);
    trunk([[-21,146,-16,3.4],[-20,150,-20,2.97],[-25,152,-23,2.5],[-29,152,-31,1.8],[-35,148,-34,1.3],[-41,149,-37,0.71]],1.2,'spruce_wood');
    limb([[-28,152,-30,1.25],[-33,154,-31,0.93],[-35,156,-32,0.71]],grain);
    limb([[-18,150,-20,1.85],[-25,158,-22,1.4],[-29,158,-25,1.15],[-31,159,-28,0.67]]);
    limb([[-35,149,-34,1.1],[-39,144,-35,0.77],[-42,141,-38,0.61]],grain);
    // Counterweight above the western nave. The tree grows around the
    // tower in depth as well as out over the front of the cliff.
    limb([[-22,151,-12,2.9],[-28,167,1,2.15],[-35,176,12,1.5],[-48,187,22,.94],[-57,192,27,.62]]);
    limb([[-35,176,12,1.6],[-45,178,7,1.2],[-53,177,4,.69]],grain);
    limb([[-28,167,1,2],[-38,162,0,1.32],[-47,167,-9,.63]]);
    limb([[-49,187,22,.91],[-55,200,14,.84],[-57,203,11,.63]],grain);
    limb([[-38,172,-38,1],[-38,175,-41,.85],[-42,171,-45,.62]],grain);
    limb([[-40,142,-36,1.14],[-42,141,-38,1.25],[-45,138,-36,.86],[-47,140,-38,.68]]);
    // Fans grow from forked twigs. Centres of the overlapping pads have
    // real wood, with a thinning edge of individual golden leaves.
    function fan(start,tip,span,depth) {
        const [x,y,z]=start, [u,v,w]=tip;
        const branch=[u,v-3,w,.95];
        limb([[x,y,z,1.25],[(x+u)*.5,(y+v)*.5-2,z,.86],branch],grain);
        for(let i=0;i<11;i++) {
            const a=i*2.399, radius=i===0?0:.43+.47*hash(x,i,z);
            const cx=u+round(span*radius*cos(a)),cz=w+round(depth*radius*sin(a));
            const cy=v-round(radius*radius*3+hash(i,v,x)*1.7);
            const rx=span*(.24+.27*hash(cz,i,cx)), rz=depth*(.22+.24*hash(cx,i,cz));
            const ry=1.25+hash(i,cz,cx)*1.35;
            limb([branch,[cx,cy-1,cz,.66]],i%3===0?grain:leaves);
            for(let j=-ceil(rx);j<=rx;j++) for(let k=-ceil(rz);k<=rz;k++) {
                const edge=(j/rx)**2+(k/rz)**2;
                const X=cx+j,Z=cz+k;
                const f=1.15-edge-.34*hash(X,cy,Z);
                if(f<=0 || (f<.16 && hash(X+1,cy,Z)>.45)) continue;
                const h=ry*Math.sqrt(f);
                for(let Y=cy-Math.floor(h*.82);Y<=cy+h;Y++) {
                    if(read(X,Y,Z)!=='air') continue;
                    const n=hash(X,Y,Z);
                    put(X,Y,Z,n<.025 ? opal : n<.043 ? 'honey_block' : leaves);
                }
            }
        }
    }
    fan([-28,183,-31],[-27,183,-31],8,6);
    fan([-31,179,-32],[-33,183,-34],7,6);
    fan([-39,177,-39],[-36,181,-36],7,5);
    fan([-39,177,-39],[-41,177,-40],11,8);
    fan([-39,177,-39],[-44,174,-41],8,6);
    fan([-40,169,-40],[-44,171,-44],8,5);
    fan([-42,164,-43],[-45,164,-46],9,6);
    fan([-47,159,-47],[-47,158,-48],6,6);
    fan([-48,155,-49],[-50,156,-51],8,6);
    fan([-52,149,-52],[-54,151,-53],10,6);
    fan([-56,146,-55],[-56,147,-55],6,5);
    fan([-50,148,-49],[-50,148,-48],6,5);
    fan([-47,151,-46],[-47,150,-45],4,4);
    fan([-29,158,-25],[-28,160,-28],7,5);
    fan([-31,159,-28],[-32,160,-30],8,6);
    fan([-35,156,-32],[-37,157,-34],8,5);
    fan([-41,149,-37],[-40,154,-37],6,6);
    fan([-42,141,-38],[-41,141,-37],5,4);
    fan([-42,141,-38],[-47,143,-38],5,4);
    fan([-35,148,-34],[-33,153,-34],5,4);
    fan([-29,168,-34],[-30,171,-36],5,4);
    fan([-57,192,27],[-60,202,29],13,9);
    fan([-57,203,11],[-58,211,12],10,8);
    fan([-53,177,4],[-57,185,4],9,7);
    fan([-47,167,-9],[-49,170,-8],8,6);
    fan([-42,171,-45],[-41,173,-46],6,4);

    function knot(x,y,z) {
        for(let k=z-10;k<=z+4;k++) {
            if(!read(x,y,k).includes('_wood[') || read(x,y,k-1)!=='air') continue;
            put(x,y,k-1,star);
            break;
        }
    }
    for(const pos of [[55,50,-27],[45,71,-32],[30,84,-35],[28,95,-30],[15,113,-30],
        [5,118,-31],[-11,138,-23],[-22,153,-12],[-24,169,-30],[-34,162,-38],[-38,172,-37],
        [-45,156,-47],[-53,149,-53],[-30,152,-32],[-36,148,-34],[-31,46,-39],
        [-28,54,-42],[-21,73,-40],[-25,92,-28],[-25,107,-21],[-25,119,-19]]) knot(...pos);

    // Leaves caught in a loose updraft in front of the sky bridge.
    for(let i=0;i<31;i++) {
        const t=i/30;
        const x=round(23+70*t), z=round(-20-23*t+hash(i,24,1)*6);
        const y=round(161-32*t-13*sin(t*Math.PI)+hash(i,29,11)*7);
        if(read(x,y,z)!=='air') continue;
        put(x,y,z,leaves);
        if(i%7===2 && read(x+1,y,z)==='air') put(x+1,y,z,leaves);
    }
    // Vestiges of moss and hanging gardens where roots enter the palace.
    for(const [x,y,z] of [[25,54,-43],[46,67,-31],[30,84,-36],[32,74,-39],[-28,54,-43],
        [-19,71,-40],[-25,101,-24],[-51,58,25],[30,51,44],[19,108,-29],[6,118,-31]]) {
        for(let u=x-4;u<=x+4;u++) for(let w=z-4;w<=z+4;w++) {
            const r=(u-x)**2+(w-z)**2;
            if(r>16 || hash(u,y,w)>.84-.034*r) continue;
            for(let h=y+6;h>=y-6;h--) {
                if(read(u,h,w)==='air' && read(u,h-1,w).includes('_wood[')) {
                    put(u,h,w,'azalea_leaves[persistent=true]');
                    break;
                }
            }
        }
    }
};
