'use strict';

// Cloud silhouettes come entirely from the same world blocks as the city.
// Combine the lobes before shading, so the seams between them stay invisible.
module.exports = function clouds({get,set,ground}, lots=[], rooms=[]) {
    const {abs,ceil,cos,floor,max,min,sin,sqrt}=Math;
    const width=512, layer=width*width, field=new Uint8Array(layer*368);
    const key=(x,y,z)=>(y+48)*layer+(z+256)*width+x+256;
    const dirs=[-1,1,-width,width,-layer,layer];
    const touched=[];
    // Empty interior air is still part of the building. Reserve rooms before
    // growing the clouds, including the upper half of open and ruined halls.
    const bounds=new Array(layer);
    function protect(x1,x2,z1,z2,base,top) {
        for(let z=z1;z<=z2;z++) for(let x=x1;x<=x2;x++) {
            if(abs(x)>245 || abs(z)>245) continue;
            const col=(z+256)*width+x+256;
            (bounds[col]??=[]).push([base-1,top+1]);
        }
    }
    for(const {x,z,w,d,y,floors} of lots.concat(require('./fragments').houses))
        protect(x-1,x+w,z-1,z+d,y,y+6*floors+ceil(max(w,d)/2)+2);
    for(const {x,z,rx,rz,base,top} of rooms) protect(x-rx,x+rx,z-rz,z+rz,base,top);
    function interior(x,y,z) {
        const bands=bounds[(z+256)*width+x+256];
        if(bands) for(const [lo,hi] of bands) if(y>=lo && y<=hi) return true;
        return false;
    }
    function clear(x,y,z) {
        if(interior(x,y,z) || y<ground(x,z)+6) return false;
        for(let h=-5;h<=2;h++) if(get(x,y+h,z)!=='air') return false;
        return get(x+1,y,z)==='air' && get(x-1,y,z)==='air' &&
            get(x,y,z+1)==='air' && get(x,y,z-1)==='air';
    }
    function lobe(cx,cy,cz,rx,ry,rz) {
        const r=1.1, bank=cy>80;
        for(let z=ceil(cz-rz*r);z<=cz+rz*r;z++) for(let x=ceil(cx-rx*r);x<=cx+rx*r;x++) {
            if(abs(x)>245 || abs(z)>245 || ground(x,z)===191) continue;
            const a=(x-cx)/rx, b=(z-cz)/rz;
            const contour=1-a*a-b*b+.043*sin(.46*x+.55*z)+.031*cos(.73*x-.17*z);
            if(contour<=0) continue;
            const base=cy+1.13*sin(.21*x+.15*z)+.57*cos(.57*z-.23*x);
            const ceiling=ry*sqrt(contour);
            const lo=max(ground(x,z)+6,ceil(base-ceiling*(bank ? .88 : .66)));
            // Dip below the lower portal instead of slicing a rectangular
            // hole out of the bank. Leave the arches and lookout unobstructed.
            const radius=Math.hypot((x+76)/22,(z+46)/20);
            const rim=bank || cy>=48 && z<=-54 ? Infinity :
                22+64*max(0,radius-.54)**2+1.6*sin(.56*x+.42*z);
            for(let y=lo;y<=min(base+ceiling,rim);y++) {
                const k=key(x,y,z);
                // Protect inhabited volumes, not just the block underfoot.
                // No cloud may enter a stairwell, cut through a pier or cover a light.
                if(field[k] || !clear(x,y,z)) continue;
                field[k]=1;
                touched.push(k);
            }
        }
    }
    function roll(x,y,z,rx,ry,rz,seed) {
        lobe(x,y,z,rx,ry,rz);
        for(let i=0;i<11;i++) {
            const a=i*2.399+seed, w=.25+.18*(.5+.5*sin(3.44*i+seed));
            const dx=rx*sin(a), dz=rz*cos(a);
            const u=x+dx*.78, v=z+dz*.78;
            const h=y+ry*(.21+.35*cos(7*a));
            const r=max(2.1,min(rx*w,ry*.84));
            lobe(u,h,v,rx*w,r,rz*w);
            if(i%2===0) lobe(u+dx*.12,h+.57*r,v-rz*w*.43,rx*w*.6,r*.66,rz*w*.72);
        }
    }
    // Three staggered depths through the gorge. A lower tier is visible
    // below the floating bookshops, another curls up behind the arches.
    roll(-54,-3,-96,28, 7,15,1);
    roll(-28,10,-96,21, 5, 9,7);
    roll(-64,17,-85,21, 5,10,2);
    roll(-85, 9,-79,31, 8,18,2);
    roll( -9, 8,-63,24, 8,15,3);
    roll(-44,19,-53,24, 6, 9,6);
    // Two oblique ribbons frame the lights of the houses far below. Their
    // scalloped ends stop short of the buttresses under the town.
    roll(-10,21,-56,12, 3, 5,5);
    roll(-21,23,-53, 8, 3, 4,3);
    roll(-30,27,-54,10, 3, 4,7);
    lobe(-25,24,-51, 9, 2, 3);
    roll(-42,31,-52,11, 4, 5,3);
    roll(-51,39,-44,12, 5, 7,3);
    roll(-47,53,-43,10, 4, 4,4);
    roll(-41,48,-49, 8, 4, 5,2);
    roll(-33,52,-41, 7, 3, 5,1);
    roll(-24,51,-41,11, 3, 5,7);
    roll(-31,55,-52, 6, 2, 3,3);
    roll(-80,56,-46,27, 5, 5,1);
    roll(-107,57,-40,19, 6, 6,6);
    roll(-11,51,-28,14, 4, 9,4);
    roll( -2,56,-30,14, 7,11,2);
    roll(-86,34,-50,33,13,10,7);
    roll(-99,45,-46,21,10,10,8);
    roll(-123,39,-40,14, 8, 9,8);
    roll(-112,13,-74,24,10,20,2);
    // Turn a low lip of pearl mist under the bookshop. Its upper fold stops
    // above eye height and well clear of the parapet outside the arch.
    roll(-69,24,-56,15,6,6,6);
    lobe(-63,29,-64,13,3,5);
    roll(-84,26,-56,13,5,5,1);
    roll(-86,48,-56,15,5,4,3);
    roll(-71,49,-56,11,4,4,6);
    roll(-118, 4,-23,28,11,16,7);
    roll(-107,-6,30,34,10,15,2);
    roll(-28,  0,43,44,10,22,4);
    roll(-74, 13,59,26,11,14,5);
    roll(-15, 11, 5,29,11,20,1);
    require('./high_clouds')(roll,lobe);

    // Remove isolated chips left by the clearances around cornices.
    // Keep the full volume. A hollow bank exposes its far inner wall through
    // the translucent near face, even with ordinary back-face culling.
    let low=0,high=0;
    for(const k of touched) {
        if(!dirs.some(d=>field[k+d])) field[k]=0;
    }
    // Intersections between lobes can leave small enclosed bubbles. Flood
    // only the gaps within each column's vertical extent. A route out of
    // that extent means open air, including real gaps between distant banks.
    const bottom=new Int32Array(layer).fill(field.length), top=new Int32Array(layer);
    for(const k of touched) if(field[k]) {
        const c=k%layer;
        bottom[c]=min(bottom[c],k);
        top[c]=max(top[c],k);
    }
    const seen=new Set();
    for(let c=0;c<layer;c++) for(let k=bottom[c]+layer;k<top[c];k+=layer) {
        if(field[k] || seen.has(k)) continue;
        const pocket=[k];
        seen.add(k);
        let outside=false;
        for(const p of pocket) for(const d of dirs) {
            const n=p+d;
            if(field[n] || seen.has(n)) continue;
            if(n<bottom[n%layer] || n>top[n%layer]) {outside=true; continue;}
            pocket.push(n);
            seen.add(n);
        }
        if(outside || !pocket.every(p=>clear(p%width-256,floor(p/layer)-48,floor(p/width)%width-256))) continue;
        for(const p of pocket) {
            field[p]=1;
            touched.push(p);
        }
    }
    // A thin tip can still sit deep in another fold. Keep the most
    // transparent material on the rim, off the shaded underside and out
    // of notches surrounded by solid cloud.
    function openRim(k) {
        let covered=0, filled=0;
        for(let dz=-width;dz<=width;dz+=width) for(let dx=-1;dx<=1;dx++) {
            const p=k+dx+dz;
            covered+=field[p+layer];
            filled+=field[p]+field[p-layer];
        }
        const total=filled+covered;
        return total<12 && (covered<3 || total<8);
    }
    for(const k of touched) {
        if(!field[k]) continue;
        const x=k%width-256, y=floor(k/layer)-48,z=floor(k/width)%width-256;
        // Estimate the normal over multiple blocks. A one-cell test makes every
        // stair on a slope a separate bright stripe. Light comes from the east.
        let light=0, neighbours=0;
        for(const d of dirs) neighbours+=field[k+d];
        for(const r of [1,2,4]) {
            light+=(field[k-r*layer]-field[k+r*layer])*2+field[k-r]-field[k+r];
        }
        const blocked=field[k+5*layer+4]+field[k+10*layer+9];
        light-=2*blocked;
        const thin=neighbours<=2 || !field[k+2*layer] && !field[k-2*layer] &&
            (!field[k-layer] || !field[k-width]);
        // Keep a warm, unbroken lip on exposed upper banks, never a stripe
        // down through the interior where one lobe meets the next.
        const sunlitTop=y>80 && light>=6 && !field[k+layer] && !blocked;
        const mist=thin && light>=0 && openRim(k);
        const id=mist ? 'wisp' : sunlitTop || light>=7 ? 'pearl' : light>=3 ? 'silver' :
            light<=-5 ? 'shadow' : 'lilac';
        set(x,y,z,'gytrinket:cloud_'+id);
        if(y>80) high++; else low++;
    }
    console.log(low+' low and '+high+' high cloud blocks');
};
