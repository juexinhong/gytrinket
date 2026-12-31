'use strict';
// Run with node src/tools/golden_island/build.js. No dependencies, no world save access.
const fs = require('node:fs');
const path = require('node:path');
const zlib = require('node:zlib');
const assert = require('node:assert/strict');
const side = 576, half = side/2, area = side*side, layers = 384;
const heights = new Uint8Array(area).fill(255);
const voxels = new Uint16Array(area*layers);
const names = ['air'], ids = new Map([['air',0]]);
const column = (x,z) => (z+half)*side+x+half;
const index = (x,y,z) => (y+64)*area+column(x,z);
const ground = (x,z) => heights[column(x,z)]-64;
function terrain(x,z,y) {
    if (!Number.isInteger(y) || y < -63 || y > 190 || Math.max(Math.abs(x),Math.abs(z)) >= half)
        throw Error('Invalid terrain ' + [x,y,z]);
    heights[column(x,z)] = y+64;
}
function set(x,y,z,id) {
    if (!Number.isInteger(x) || !Number.isInteger(y) || !Number.isInteger(z)
        || y < -63 || y >= layers-64 || Math.max(Math.abs(x),Math.abs(z)) >= half || !id)
        throw Error('Invalid block ' + [x,y,z,id]);
    let n=ids.get(id);
    if (n === undefined) {
        n = names.length;
        ids.set(id,n);
        names.push(id);
    }
    voxels[index(x,y,z)] = n;
}
const get = (x,y,z) => names[voxels[index(x,y,z)]];
const {lots,skyline} = require('./layout')({set,get,ground,terrain});

// Test the walking surface including both sides of chunk boundaries, with two blocks of headroom.
function walk(x,y,z) {
    assert(ground(x,z)<=y, 'Buried street at '+[x,y,z]);
    assert.notEqual(get(x,y,z),'air','Missing paving at '+[x,y,z]);
    for (let h=1;h<=2;h++) assert.equal(get(x,y+h,z),'air','Blocked at '+[x,y+h,z]);
}
for(let y=46;y<layers-64;y++) assert.equal(get(-9,y,-159),'air','Arrival obstruction');
for(let x=-9;x<=-6;x++) walk(x,45,-159);
for(let z=-159;z<=-151;z++) walk(-6,z<=-158?45:44,z);
for(let x=-6;x<=-3;x++) walk(x,44,-151);
for(let x=-3;x<=31;x++) walk(x,Math.min(44,Math.max(39,49-x)),-151);
for(let z=-151;z<=-123;z++) walk(31,Math.max(32,Math.min(39,-92-z)),z);
for(let x=23;x<=31;x++) walk(x,32,-123);
for(let z=-123;z<=-64;z++) walk(23,32,z);
const {deck,northDeck,approach}=require('./fragments');
for(let x=15;x<=23;x++) walk(x,32,-86);
for(let z=-86;z<=-64;z++) walk(15,approach(z),z);
for(let x=-76;x<=15;x++) walk(x,deck(x),-64);
for(let z=-64;z<=-36;z++) walk(-76,northDeck(z),z);
for(let z=-50;z<=-32;z++) for(let x=-78;x<=-74;x++) walk(x,32,z);
for(let x=-141;x<=24;x++) if (x<=-114 || x>=-38) walk(x,32,2);
assert(names.length<=32768 && names.includes('gytrinket:golden_leaves'));
require('./routes')({get,ground,index,half,lots,layers,skyline});
const chunks = [], header=Buffer.alloc(8);
header.write('GIS2');
header.writeUInt16BE(side/16,4);
header.writeUInt16BE(names.length,6);
chunks.push(header);
for (const name of names) {
    const b=Buffer.from(name.includes(':')?name:'minecraft:'+name,'ascii');
    const size=Buffer.alloc(2);
    size.writeUInt16BE(b.length);
    chunks.push(size,b);
}
// Later carving can remove an entire crossbeam and leave the last link
// floating in the room. Follow the chain all the way up to its anchor.
const hanging=ids.get('lantern[hanging=true]');
// The pane emits light itself. Check all four sides of each light source,
// including hidden vanilla light blocks and windows across chunk borders.
const {besideGlass}=require('./glazing');
const lightSources=names.map(id=>/^(?:shroomlight|glowstone|sea_lantern|(?:ochre|verdant|pearlescent)_froglight|gytrinket:gilded_lamp|light\[)/.test(id));
let count=0;
for (let z=-half; z<half; z+=16) for (let x=-half;x<half;x+=16) {
    const tile=Buffer.alloc(260);
    for(let dz=0;dz<16;dz++) tile.set(heights.subarray(column(x,z+dz),column(x,z+dz)+16),16*dz);
    const blocks=[];
    for(let h=0;h<layers;h++) for(let dz=0;dz<16;dz++) {
        let i=h*area+column(x,z+dz);
        for(let dx=0;dx<16;dx++,i++) if(voxels[i]) {
            if(lightSources[voxels[i]]) assert(!besideGlass(get,x+dx,h-64,z+dz),
                'Lamp against glazing at '+[x+dx,h-64,z+dz]);
            if(voxels[i]===hanging) {
                let y=h-63;
                while(get(x+dx,y,z+dz)==='chain') y++;
                const anchor=get(x+dx,y,z+dz);
                assert(anchor && !/^(air|light\[|vine\[)/.test(anchor),
                    'Missing lantern support above '+[x+dx,h-64,z+dz]);
            }
            blocks.push((h<<23)|(dz<<19)|(dx<<15)|voxels[i]);
        }
    }
    count+=blocks.length;
    tile.writeInt32BE(blocks.length,256);
    const buf=Buffer.allocUnsafe(blocks.length*4);
    blocks.forEach((v,i)=>buf.writeInt32BE(v,i*4));
    chunks.push(tile,buf);
}
const output=path.resolve(__dirname,'../../main/resources/data/gytrinket/structure/golden_island.bin');
const bytes=zlib.gzipSync(Buffer.concat(chunks),{level:9});
if(process.argv.includes('--check')) assert(bytes.equals(fs.readFileSync(output)),'Rebuild golden_island.bin');
else fs.writeFileSync(output,bytes);
console.log('Golden Island: '+count+' blocks, '+names.length+' states, '+bytes.length+' bytes, street checks passed.');
