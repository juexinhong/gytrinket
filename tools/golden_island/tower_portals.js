'use strict';
const {glass,star,gilded} = require('./glazing');

// Three public entrances in addition to the lower gate. The suspended
// street meets the second library. The upper bridges cross the fourth.
module.exports = function portals({facade,step,drop,masonry,pale,trim,carved,stoneWall,cap,opal,lamp,gold}) {
    const {abs,min,max}=Math;
    const slate='deepslate_tiles';
    // A vaulted passage cut through the tower wall and the great roots.
    for(const i of [0,1,3]) {
        const gate=i===0, wall=facade(i), base=gate?72:112;
        const end=gate?47:34;
        for(let d=9;d<=end;d++) for(let s=-4;s<=4;s++) {
            const a=abs(s);
            const high=gate ? d>29 ? 15-a : 6 : d>20 ? 11-a : 6;
            for(let h=1;h<=high;h++) wall(s,d,base+h,'air');
            if(d<13) continue;
            if(d>=(gate?27:22)) {
                const id=a===4 ? pale : a===3 ? (d%5===0 ? lamp : gold) :
                    a===0 && d%4===0 ? carved : masonry(s,base,d);
                wall(s,d,base,id);
                if(d>=(gate?32:26)) wall(s,d,base-1,trim);
            }
        }
        if(gate) continue;
        // Corbelled platforms, bronze mullions and a keystone lantern.
        for(let s=-6;s<=6;s++) for(let d=24;d<=34;d++) {
            const a=abs(s), arch=12-a;
            if(d>26) {
                const depth=min(6,36-d);
                for(let k=1;k<=depth;k++) wall(s,d,base-k,k===depth ? trim : masonry(s,k,d));
                if(a>=5) wall(s,d,base,a===6?pale:trim);
            }
            if(d>30) {
                if(a===6) {
                    wall(s,d,base+1,d===34?carved:cap);
                    if(d===34) wall(s,d,base+2,'lantern');
                }
                continue;
            }
            if(d>=26) for(let h=1;h<=14;h++) {
                const outside=d===30;
                if(a<5 && h<arch) continue;
                const frame=h===arch || (a===5 && h<=arch);
                wall(s,d,base+h,frame ? outside ? pale : trim :
                    h===14||h===1 ? carved : a===6&&h===9 ? opal : masonry(s,h,d));
            }
            if(d===30) {
                wall(s,d+1,base+14,trim);
                wall(s,d+1,base+15,a===5?carved:cap);
                if(a===5) wall(s,d+1,base+16,'lantern');
                if(a<5) wall(s,d+1,base+arch,a===0?gold:step(i+(s<0?3:1),'top'));
            }
        }
        drop(wall,0,28,base+12,3);
    }

    // North porch with a steep gable set against the tapered nave. Recess
    // the amber glazing behind stone tracery and leave the doors open below.
    const wall=facade(0);
    for(let s=-11;s<=11;s++) {
        const a=abs(s), apex=99-a, arch=92-a;
        for(let d=33;d<=47;d++) {
            const face=d===46||d===44||d===39;
            const rib=a===8||a===11;
            for(let y=66;y<=72;y++) wall(s,d,y,y===72 ?
                a===3 ? gold : a===4 || a>=9 ? pale : masonry(s,y,d) :
                y===71 || y===67 ? trim : masonry(s,y,d));
            for(let y=73;y<=apex;y++) {
                const clear=a<7 && y<arch-(d===47 ? -1 : 0);
                if(clear) {
                    if(d>=38 || a<5) wall(s,d,y,'air');
                    continue;
                }
                const edge=a===7&&y<=arch || y===arch;
                const id=y===apex ? slate : y===apex-1 ? pale :
                    rib && y%8===0 ? carved : rib || face&&edge ? pale : face||d===47 ? trim : masonry(s,y,d);
                if(d===47 && !rib && !edge && y<apex-2) continue;
                if(d>38 || y>=apex-2 || a>6) wall(s,d,y,id);
            }
            if(d>=40 && d<=46 && a<7) {
                const border=d===46 ? 1 : d===44 ? 0:-1;
                if(border>=0) {
                    wall(s,d,arch+border,!a ? gold : step(s<0?3:1,'top'));
                    wall(s,d,arch+border+1,pale);
                }
            }
            if(d>=34) {
                wall(s,d,apex+1,a===0 ? trim : step(s<0?1:3,'bottom','deepslate_tile'));
                if(d===47) wall(s,d+1,apex+1,a===0 ? gold:step(s<0?1:3));
            }
        }
        // Insert the transom after carving all nine layers of the arch.
        if(a<=6) {
            const d=40;
            const sill=72+(a<=3 ? 10-a : 1);
            for(let y=sill;y<arch;y++) {
                const jamb=a===4 || a===6 || (a===0 && y<89);
                const archBar=y===arch-1 || y===sill || y===83-a%2;
                const light=a===5 ? (y%6===0) : y===88-a || (a===1&&y===84);
                const id=jamb ? (y===sill || y===arch-1 ? carved:trim) :
                    archBar ? 'cut_copper' : 'air';
                wall(s,d,y,id);
                wall(s,d+1,y,jamb?stoneWall:y===sill?gold:archBar?'cut_copper':light||y===arch-2?star:glass);
                if(a===2 && y<=87 || y===84-a) wall(s,d+2,y,'iron_bars[north=true,south=true]');
            }
            if(a<=3) wall(s,d+1,sill-1,a===0 ? gold:step(s<0?3:1,'top'));
        }
        if(a===9 || a===10) for(let y=75;y<=85;y++) {
            wall(s,45,y,y===75||y>=85 ? trim : 'air');
            wall(s,46,y,y===75||y>=85 ? carved : y===84 ? star : glass);
        }
        if(a===8 || a===11) {
            const h=a===8?97:94;
            for(let y=69;y<=h;y++) {
                wall(s,47,y,y===74||y===86||y===h?carved:trim);
                wall(s,48,y,y===74||y===86||y===h?pale:stoneWall);
            }
            wall(s,47,h+1,gold);
            wall(s,47,h+2,'lantern');
        }
        if(a===6) for(const d of [35,43,47]) {
            wall(s,d,73,carved);
            wall(s,d,74,gilded);
            wall(s,d,75,trim);
            wall(s,d,76,cap);
        }
    }
    for(const s of [-4,4]) drop(wall,s,44,88,5);
    for(let h=100;h<=103;h++) wall(0,47,h,h===103?'lantern':h===102?gold:carved);
};
