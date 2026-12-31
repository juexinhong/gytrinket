'use strict';

// Both the cache writer and the structural audit replay this same sequence.
// A room is reported after its volume has been defined, before clouds are drawn.
module.exports = function layout(api,onStage=()=>{}) {
    const rooms=[];
    const world={...api,room(region) {
        rooms.push(region);
        api.room?.(region);
    }};
    function place(name,...args) {
        onStage(name);
        return require('./'+name)(world,...args);
    }
    const lots=place('valley');
    place('fragments');
    place('tower');
    place('ramparts');
    place('annex');
    place('alleyways',lots);
    const skyline=place('skyline',lots);
    lots.push(...place('basin'));
    place('clouds',lots,rooms);
    return {lots,skyline,rooms};
};
