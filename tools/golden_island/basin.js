'use strict';
const {glass,star} = require('./glazing');

// A lower street branching north off the stone viaduct. The shopfronts
// turn towards the lane. Their back windows look out between the cloud banks.
module.exports = function lowerWard({get,set,ground}) {
    const lots = [
        {x:-8, z:-43,y:21,w:9,d:9,front:'south',seed:4,floors:2,ruin:true},
        {x:-19,z:-45,y:21,w:9,d:11,front:'south',seed:3,floors:2},
        {x:-29,z:-47,y:21,w:9,d:9,front:'south',seed:8,floors:3,ruin:true},
        {x:-13,z:-30,y:21,w:9,d:9,front:'east',seed:7,floors:3}
    ];
    const trim='polished_andesite', cap='chiseled_stone_bricks';
    const wall=(x,y,z)=> {
        const n=Math.abs((x*47+z*37+3*y+Math.floor(y/3)*x)%47);
        return n<5?'cracked_stone_bricks':n<9?'andesite':n===12?'mossy_stone_bricks':'stone_bricks';
    };
    function work(x,y,z,id) {
        if(get(x,y,z)!=='air') throw Error('Lower ward overlaps '+[x,y,z,get(x,y,z)]);
        set(x,y,z,id);
    }
    // Each tenement stands on its own little spur. Corners carry the load
    // all the way down to the gorge floor. Recessed bays shelter the gaps.
    for(const {x,y,z,w,d,floors} of lots) {
        for(let u=0;u<w;u++) for(let v=0;v<d;v++) {
            const a=x+u,b=z+v;
            for(let k=y;k<=y+floors*6+10;k++) if(get(a,k,b)!=='air')
                throw Error('Blocked house in the gorge at '+[a,k,b]);
            const i=Math.min(u,w-1-u), j=Math.min(v,d-1-v);
            const pier=i>=1&&j>=1&&i<=2&&j<=2;
            const start=pier ? ground(a,b)+1 : y-(i&&j?7+Math.max(0,4-Math.abs(u-4)):2);
            for(let h=start;h<y;h++) {
                const face=!i||!j;
                const cornice=h===y-1 || h===y-6 || h%12===2;
                const lamp=j===1 && u===4 && h>=y-5 && h<=y-3;
                work(a,h,b,lamp ? h===y-3 ? star : glass :
                    cornice ? (face && (i===1 || j===1) ? cap:trim):wall(a,h,b));
            }
        }
    }
    require('./town')({set,get},lots);
    function lane(x,y,z,id,side) {
        work(x,y,z,id);
        work(x,y-1,z,side ? trim:wall(x,y-1,z));
        if(side) {
            if((x+z)%7===0) {
                work(x,y+1,z,cap);
                work(x,y+2,z,'lantern');
            } else work(x,y+1,z,'stone_brick_slab');
        }
    }
    // Leave the original pier lamps in place. Eleven steps descend to Y21.
    for(let x=-4;x<=-2;x++) set(x,33,-3,'air');
    for(let z=-4;z>=-30;z--) {
        const y=Math.max(21,Math.min(32,z+38));
        const step=z<=-6&&z>=-16;
        for(let x=z<=-22?-4:-6;x<=0;x++) {
            const rail=x===-6 || x===0;
            const side=rail && !(x===-6 && z<=-21);
            lane(x,y,z,rail ? trim : step ? 'stone_brick_stairs[facing=south]' : wall(x,y,z),side);
        }
        if(z===-7||z===-19||z===-29) for(const x of [z===-29?-4:-5,-1])
            for(let h=ground(x,z)+1;h<y-1;h++) work(x,h,z,h%8===0?trim:wall(x,h,z));
    }
    // The last landing turns behind the tallest house. No barrier across
    // the four doorways or the central crossing.
    for(let z=-31;z>=-38;z--) {
        const left=z>=-34 ? z+9:-26, right=z>=-34 ? 0:z===-35?-20:-21;
        for(let x=left;x<=right;x++) {
            const edge=(z===-31&&(x<-13 || x===-5)) || x===0 || x===left;
            lane(x,21,z,edge || x%5===0 ? trim:wall(x,21,z),edge);
        }
    }
    return lots;
};
