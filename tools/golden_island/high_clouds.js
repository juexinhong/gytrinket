'use strict';

// Sculpt the high banks on the far side of the gorge. Several lobes rise
// above the town, leaving an open band around the spire and the old tree.
module.exports = function highClouds(roll,lobe) {
    // Windward ridge behind the eastern hillside.
    roll(149,193,-19,43,18,17,3);
    roll(110,219, -8,25,20,18,4);
    roll(100,199, -9,24,15,14,8);
    roll( 86,185,  1,17,11,10,5);
    roll( 74,176,  2,15, 8, 9,9);
    lobe( 64,171, -2, 9, 4, 6);
    // A turbulent leading edge, with a dark notch beyond it.
    roll(  4,210, 14,21, 9,11,4);
    roll(-11,218, 19,23,11,12,2);
    roll(-16,231, 21,13,10,10,3);
    roll(-31,217, 25,11, 8,10,8);
    roll(-35,202, 14, 9, 4, 8,6);
    roll( 14,195, 17,17, 5, 9,1);
    lobe( 30,190, 13,10, 3, 6);
    roll( 41,187, 15,10, 4, 7,5);
    lobe( 55,182, 17, 7, 3, 6);
    roll( 55,172,  7, 7, 3, 5,2);
    lobe( 48,173,  4, 6, 2, 4);
    lobe(  7,178, 13,10, 2, 3);
    roll( -1,180, 11, 8, 4, 5,4);
    roll( 24,202, 26,19, 7, 9,7);
    lobe(-20,188, 12, 6, 3, 4);
    // Long low plumes under the high bridges and behind their silhouettes.
    roll( 28,113, 50,36,12,15,5);
    roll( -5,125, 43,25,19,17,2);
    roll(-28,143, 48,20,17,16,6);
    roll( 55,128, 52,25,12,15,4);
    // The western arcade frames a bank below the golden boughs.
    roll(-186,142,  9,32,21,16,6);
    roll(-161,137, 15,21,12,13,1);
    roll(-145,123, 18,19,10,13,4);
    // A separate staggered profile from the roof and the south quarter.
    roll(-51,106,-189,31,10,15,3);
    roll(-22,114,-185,23,16,12,1);
    roll( 15,101,-172,32, 7,11,2);
    roll(-94,157,146,36,14,21,5);
    roll(-57,151,152,32,11,16,8);
    roll( 88,147,114,33,14,18,7);
};
