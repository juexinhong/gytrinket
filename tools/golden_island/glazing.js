'use strict';

// Grid coordinates are written directly into a chunk. Do not rely on neighbour updates
// to extend a pane across a window, especially across the edge of a chunk.
const glass = 'gytrinket:amber_glass';
const star = 'gytrinket:star_glass';
const paneX = 'gytrinket:amber_glass_pane[east=true,west=true]';
const paneZ = 'gytrinket:amber_glass_pane[north=true,south=true]';
const starX = 'gytrinket:star_glass_pane[east=true,west=true]';
const starZ = 'gytrinket:star_glass_pane[north=true,south=true]';
const gilded = 'gytrinket:gilded_lamp';

function pane(facing, crowned=false) {
    const alongX=facing==='north' || facing==='south';
    return crowned ? (alongX ? starX : starZ) : (alongX ? paneX : paneZ);
}

function besideGlass(get,x,y,z) {
    return get(x-1,y,z).includes('glass') || get(x+1,y,z).includes('glass') ||
        get(x,y,z-1).includes('glass') || get(x,y,z+1).includes('glass');
}

module.exports = {glass, star, paneX, paneZ, starX, starZ, pane, gilded, besideGlass};
