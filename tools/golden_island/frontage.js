'use strict';

// Trace inwards from the first street block. Some stepped wings recess the
// window two or three blocks behind the grille. Stop at the first solid wall.
module.exports = function windows(get,lots,column) {
    const columns=new Map();
    for (const {x,y,z,w,d,floors} of lots) {
        for (const [dx,dz] of [[-1,0],[1,0],[0,-1],[0,1]]) {
            const startX=dx<0?x-1:dx>0?x+w:x;
            const startZ=dz<0?z-1:dz>0?z+d:z;
            for (let i=1;i<(dx?d:w)-1;i++) {
                const a=startX+(dz?i:0), b=startZ+(dx?i:0);
                for (let h=y+2;h<y+floors*6;h++) {
                    for (let t=1;t<=4;t++) {
                        const id=get(a-t*dx,h,b-t*dz);
                        if (/glass|shroomlight|froglight|gilded_lamp/.test(id)) {
                            const key=column(a,b);
                            if (!columns.has(key)) columns.set(key,{x:a,z:b,rows:new Set()});
                            columns.get(key).rows.add(h);
                            break;
                        }
                        if (!/^(air|light\[|vine\[|iron_bars|.*_leaves|.*_wall\[)/.test(id)) break;
                    }
                }
            }
        }
    }
    return columns;
};

// A corbel may meet a single sill. Keep long shafts out of stacked lights,
// ending them against the lintel while the neighbouring ribs run to grade.
module.exports.pierFoot = function pierFoot(column,low,top) {
    if(!column) return low;
    const covered=[...column.rows].filter(y=>y>=low && y<=top);
    if(covered.length<5 || Math.max(...covered)-Math.min(...covered)<6) return low;
    return Math.max(...covered)+1;
};
