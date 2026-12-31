'use strict';
// Editable 16 px sources for the five cloud, two window and lamp families.
// Each palette entry has a single-character key followed by RRGGBB or RRGGBBAA.
// Run with --write to regenerate textures. Without --write this only checks them.
const fs=require('node:fs'), z=require('node:zlib'), assert=require('node:assert/strict');
const path=require('node:path');
const dir=path.resolve(__dirname,'../../main/resources/assets/gytrinket/textures/block');
const write=process.argv.includes('--write');
let files=0;
function output(name,content) {
    const file=path.join(dir,name);
    if(write) fs.writeFileSync(file,content);
    else assert(fs.readFileSync(file).equals(Buffer.from(content)),name+' differs from the pixel source');
    files++;
}
function word(i) {
    const b=Buffer.alloc(4);
    b.writeUInt32BE(i);
    return b;
}
function chunk(tag,data) {
    const b=Buffer.concat([Buffer.from(tag),data]);
    return Buffer.concat([word(data.length),b,word(z.crc32(b))]);
}
function sprite(name,size,sample,frames=1) {
    const raw=Buffer.alloc(size*frames*(size*4+1));
    let i=0;
    for(let y=0;y<size*frames;y++) {
        i++; // Unfiltered scanline.
        for(let x=0;x<size;x++) {
            const c=sample(x,y);
            assert(c && c.length===4,name+' unpainted pixel at '+[x,y]);
            for(const v of c) raw[i++]=v;
        }
    }
    output(name+'.png',Buffer.concat([
        Buffer.from('89504e470d0a1a0a','hex'),
        chunk('IHDR',Buffer.concat([word(size),word(size*frames),Buffer.from([8,6,0,0,0])])),
        chunk('IDAT',z.deflateSync(raw,{level:9})),
        chunk('IEND',Buffer.alloc(0))
    ]));
}

const {min}=Math;
function palette(spec) {
    const map={};
    for(const s of spec.trim().split(/\s+/g)) {
        let v=s.slice(1);if(v.length===6)v+='ff';
        assert.match(v,/^[a-f\d]{8}$/i,s);
        map[s[0]]=Array.from(Buffer.from(v,'hex'));
    }
    return map;
}
const bronze="k342a2b h594138 b895236 cB3733E dD99644 gF5C45C yFFE998 wFFFACC";
// Thin hammered copper stiles, smoked edges and sparse specular flecks.
const glass=palette(bronze+" a55403BEF t945733EA eAD733EB7 mFFCD6BCA pFFE59BAD fFFF8DCB3 iFFB7483C lFFAC454E oFFAD4261 .FCA53F55 uD7893C70 vA95B2D86 qF7BA6869 n9F633579 wDC8F438F x8A583AA4");
const clear=[
   "cdwwnnnnnnnwwnna",
   "teoo...lll..ooqh",
   "tunq.ll......oua",
   "au.l......i...uh",
   "au.......i....ua",
   "au......l.....vt",
   "tv............vb",
   "au...........iuh",
   "aq..i.......l.uh",
   "tu.i..........uh",
   "au.............a",
   "au......ll....uh",
   "tv.....l......vh",
   "bv...........iut",
   "beoo........ooua",
   "btnnnnnnwunnnnxc"
];
function grid(rows,x,y) {
    assert.equal(rows.length,16);
    assert.equal(rows[y].length,16,rows[y]);
    return rows[y][x];
}
function windowGlass(name,dashes){
    sprite(name,16,(x,y)=>glass[dashes[16*y+x]||grid(clear,x,y)]);
}
windowGlass('amber_glass',{51:'p',52:'f',66:'q',67:'f',82:'p',156:'q',171:'p',186:'q'});
windowGlass('amber_clear',{44:'p',59:'f',74:'p',107:'p',122:'q',180:'q',195:'q'});
windowGlass('amber_quiet',{111:'h',132:'q',169:'q',184:'p',199:'p',214:'q'});
// Lancet arch. Tarnished copper, one tapered four-point star and a slim copper sill.
const motif=[
 'ahkstthc',
 'aksttbdg',
 'akstbgya',
 'akbgyta.',
 'hbgyhv.m',
 'tbghv..p',
 'bbvi..mY',
 'hu.oloYw',
 'au..mYwW',
 'hvmpYwWW',
 'hv..mYwW',
 'au.oo.Yw',
 'tu.l..mY',
 'bu.....p',
 'bvo...lm',
 'btnnnnnw'
];
const fan={...glass,...palette("t415C5D s527676 YFFE280 wFFF7AE WFFFFE0")};
sprite('star_glass',16,(x,y)=>{
    let v=motif[y][min(x,15-x)];
    if(x>=8&&v==='Y')v='y';
    if(x>=8&&v==='c')v='b';
    if(v==='p'&&y===9)v='Y';
    if(y===9 && x>0 && x<4)v=['','u','m','Y'][x];
    return fan[v];
});
sprite('amber_edge',16,(x,y)=>glass[['b','h','b','c','d','b','t','h','b','c','b','c','b','h','k','h'][(x===7||x===8?y:x)]]);
// Recessed flame behind the iron uprights. Animate only the tongue and a few embers.
const lamp=palette(bronze+" i2E2C39 j404152 m525568 e75788B tAB6841 vB55020 oEC7621 fFFA131 lFFCC56 pFFE988 rFFF9B5 xFFFFEA");
const body=[
   "ijjjmjjjmmjjjmji",
   "mtcddggggggddctm",
   "ikbhhhhhhhhhhbki",
   "ijbgcvoovvvcgbji",
   "imkcvffoflfvdkmi",
   "ijbvoflprpfovbmi",
   "ijhoflprxrlfvhji",
   "icbflprxxrplfbci",
   "idtlprxxxxrpltdi",
   "icblprxxxxrplbci",
   "ijhflprxxrplfhji",
   "imhvoflppllfvhmi",
   "ijkbcvoffovckbji",
   "ikbkkhbbbbhkkbki",
   "mtccddggggddcctm",
   "iijmjjjjjjjjmjii"
];
const flameFrames=[
    {},
    {70:'l',71:'f',73:'o',85:'l',86:'p',87:'x',88:'x',89:'l',102:'r',103:'x',105:'p',122:'r',137:'x',149:'l',154:'x',170:'r',183:'r'},
    {72:'p',73:'r',74:'l',86:'f',87:'l',88:'x',89:'r',90:'p',104:'x',105:'x',106:'r',119:'p',121:'x',133:'l',138:'x',150:'p',153:'x',166:'p',169:'x',184:'r'}
];
sprite('gilded_lamp',16,(x,row)=>{
    let y=row%16;
    return lamp[flameFrames[Math.floor(row/16)][16*y+x]||grid(body,x,y)];
},3);
output('gilded_lamp.png.mcmeta','{\n  "animation": {"frametime": 6, "frames": [0, 1, 0, 2], "interpolate": false}\n}\n');
const lid=[
  'ijijjmmj',
  'jembcccc',
  'jmggdbhh',
  'jbgbhimm',
  'jcdbijjj',
  'jcbijjbb',
  'mchmjbcd',
  'jbimjbdg'
];
sprite('gilded_cap',16,(x,y)=>lamp[lid[min(y,15-y)][min(x,15-x)]]);
// Broad, interlocking tufts. A small palette and clusters at 1, 2 and 4 px.
const nebula=[
 'klpppoommmmmbbmk',
 'mmoooolmmmmmbbmm',
 'mmbmllmmmbbkkkmk',
 'bbbmmmkkkbklllbb',
 'kbbkkkklkkllpolk',
 'lllklpplklppoppl',
 'lpplpooolppppoll',
 'ooolllllpllllkkl',
 'poolkmmllmmmlkll',
 'plkkkmbbbkkmllpp',
 'llmmbmbbbmmkpppo',
 'klmmkkkbmkkklool',
 'kkblplkkklllkklk',
 'lklppoollpppllkl',
 'llpooollmloollmm',
 'klplllmmmllkmmmj'
];
const nv=palette('jEBF2FFB4 bD5E2F6D3 mDFECFAD4 kE9F3FCD4 lF2F9FFD5 pFAFCFFD8 oFFFFFFDF');
const wv=palette('jEFF2FF59 bD9E7F939 mE3EDFF4C kEFF2FF5C lF9FAFF6C pFAFDFF79 oFFFFFF89');
sprite('cloud',16,(x,y)=>nv[grid(nebula,x,y)]);
// Secondary tuft expands into corners rather than adding white noise.
const billow=[
 'kklplkkmmbbbmkkl',
 'llppolkkmmbmklpl',
 'pppoollkkmmkllpp',
 'oplkkkllkklloopl',
 'kkmmmkllpllpplkk',
 'bmbmkmkppplllkmm',
 'bmmkkkmklkkkmmmb',
 'kmklplkmmmmmbbbm',
 'lkllppplkmmkmmmk',
 'pllppoollkkllklp',
 'llkklpolkkllplpo',
 'mkmmkllkmmkklppl',
 'mmmbmkmmmbmkklkk',
 'kmmmbbbmmmkkkmmm',
 'llkkmmbmmkllppmk',
 'klllkmmmmbkkllkk'
];
const gauze=[
 'bbmkkmmmbbbbmkkm',
 'bmkklpkkmmbbmllk',
 'bmkppppplkmmkplk',
 'bmllkklpolkkllkm',
 'bmlmbbklppkklkmb',
 'bkmmbbkllkkkmmmb',
 'bmmbbmkklkkmbbbb',
 'bbbbmlllkkmbbbbm',
 'mmmbkpolkmbbmmmk',
 'kmmkplkmbbbmklpl',
 'lkklpkmbbmkklppl',
 'plklklkkklppolkk',
 'lklmklppppolkkkm',
 'kmmmkllpllkkmmbm',
 'mbbbmkkkmmmbbbbm',
 'bbmmbmmmmbbbmmkm'
];
sprite('cloud_tuft',16,(x,y)=>nv[grid(billow,x,y)]);
sprite('cloud_wisp',16,(x,y)=>wv[grid(gauze,x,y)]);
sprite('cloud_veil',16,(x,y)=>wv[grid(gauze,(y+5)&15,(x+12)&15)]);
console.log('Island pixel art: '+files+' files '+(write?'written':'verified')+'.');
