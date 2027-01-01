// Geodaten: Umrechnung, Kacheln, Zwischenspeicher, Höhen, Strassennetz
import Pbf from 'pbf';import {VectorTile,VectorTileFeature} from '@mapbox/vector-tile';
export const R=Math.PI/180,cl=(v,a,b)=>Math.min(b,Math.max(a,v));
export const th=v=>Math.round(v).toString().replace(/\B(?=(\d{3})+$)/g,"'");
export function lv95({lat,lon}){const p=(lat*3600-169028.66)/1e4,l=(lon*3600-26782.5)/1e4;return[2600072.37+211455.93*l-10938.51*l*p-.36*l*p*p-44.54*l**3,1200147.07+308807.95*p+3745.25*l*l+76.63*p*p-194.56*l*l*p+119.79*p**3]}
export function utm({lat,lon}){const{sin,cos,tan,sqrt}=Math,a=6378137,f=1/298.257223563,e=f*(2-f),k=.9996,p=lat*R,n=a/sqrt(1-e*sin(p)**2),t=tan(p)**2,ep=e/(1-e),c=ep*cos(p)**2,z=Math.floor((lon+180)/6)+1,A=(lon-(z*6-183))*R*cos(p);
 const M=a*((1-e/4-3*e*e/64-5*e**3/256)*p-(3*e/8+3*e*e/32+45*e**3/1024)*sin(2*p)+(15*e*e/256+45*e**3/1024)*sin(4*p)-(35*e**3/3072)*sin(6*p));
 return[z,k*n*(A+(1-t+c)*A**3/6)+5e5,k*(M+n*tan(p)*(A*A/2+(5-t+9*c+4*c*c)*A**4/24))]}
export const mx=lon=>(lon+180)/360,my=lat=>(1-Math.asinh(Math.tan(lat*R))/Math.PI)/2;
export const inCH=(la,lo)=>la>45.8&&la<47.85&&lo>5.9&&lo<10.55;

export class Geo{
 constructor(lat,lon){this.set(lat,lon);this.dem=new Map}
 set(lat,lon){this.lat=lat;this.lon=lon;this.mx=mx(lon);this.my=my(lat);this.S=40075016.686*Math.cos(lat*R)}
 xy(lat,lon){return[(mx(lon)-this.mx)*this.S,(this.my-my(lat))*this.S]}
 ll(x,y){const m=this.mx+x/this.S,n=this.my-y/this.S;return{lat:Math.atan(Math.sinh(Math.PI*(1-2*n)))/R,lon:m*360-180}}
 tile(x,y,z){const n=2**z;return[Math.floor((this.mx+x/this.S)*n),Math.floor((this.my-y/this.S)*n)]}
 txy(z,X,Y){const n=2**z;return[(X/n-this.mx)*this.S,(this.my-Y/n)*this.S]}
 px(X,Y){const t=this.dem.get((X>>8)+'/'+(Y>>8));return t?t[(Y&255)*256+(X&255)]:NaN}
 h(x,y){const n=8192*256,u=(this.mx+x/this.S)*n-.5,v=(this.my-y/this.S)*n-.5,i=Math.floor(u),j=Math.floor(v),a=u-i,b=v-j;let p=this.px(i,j);if(p!==p)return this.h0||0;let q=this.px(i+1,j),r=this.px(i,j+1),s=this.px(i+1,j+1);if(q!==q)q=p;if(r!==r)r=p;if(s!==s)s=q;return(p*(1-a)+q*a)*(1-b)+(r*(1-a)+s*a)*b}
}
/* ---- Zwischenspeicher (IndexedDB, sonst nur Arbeitsspeicher) ---- */
const mem=new Map;let dbp;
const db=()=>dbp||=new Promise(r=>{try{const q=indexedDB.open('geo3d',1);q.onupgradeneeded=()=>q.result.createObjectStore('t');q.onsuccess=()=>r(q.result);q.onerror=()=>r(null);setTimeout(()=>r(null),1500)}catch{r(null)}});
const rq=(d,m,f)=>new Promise(r=>{try{const q=f(d.transaction('t',m).objectStore('t'));q.onsuccess=()=>r(q.result);q.onerror=()=>r()}catch{r()}});
export const cacheGet=async k=>{if(mem.has(k))return mem.get(k);const d=await db();return d&&rq(d,'readonly',s=>s.get(k))};
export const cachePut=async(k,v)=>{const d=await db();if(d)await rq(d,'readwrite',s=>s.put(v,k));else{mem.set(k,v);if(mem.size>400)mem.delete(mem.keys().next().value)}};
export const cacheCount=async()=>{const d=await db();return d?await rq(d,'readonly',s=>s.count())||0:mem.size};
const b64=s=>Uint8Array.from(atob(s),c=>c.charCodeAt());
export class Loader{
 constructor(o){this.o=o;this.down={};this.stat={}}
 async net(kind,url){if(!this.o.net())throw 0;if(this.down[kind]>Date.now())throw 0;const a=new AbortController,t=setTimeout(()=>a.abort(),30000);
  try{const r=await fetch(url,{signal:a.signal});if(r.status==404||r.status==204)return new ArrayBuffer(0);if(!r.ok)throw r.status;const b=await r.arrayBuffer();this.stat[kind]={s:'live',t:Date.now()};return b}catch(e){this.down[kind]=Date.now()+45e3;throw e}finally{clearTimeout(t)}}
 async get(kind,key,url){const k=kind+'/'+key,c=await cacheGet(k);if(c&&(Date.now()-c.t<({vt:7,str:1,vrs:7,bak:14}[kind]||(key[0]=='J'?1:60))*864e5||!this.o.net())){this.stat[kind]={s:'cache',t:c.t};return c.b}
  try{const b=await this.net(kind,typeof url=='function'?await url():url);cachePut(k,{b,t:Date.now()});return b}catch{if(c){this.stat[kind]={s:'cache',t:c.t};return c.b}
   for(const p of globalThis.GEO3D_PACKS||[]){const v=p[kind]?.[key];if(v){this.stat[kind]={s:'pack',d:p.date};return b64(v).buffer}}return null}}
 async tpl(){if(this._t)return this._t;const u=this.o.tilesUrl;if(u.includes('{z}'))return this._t=u;const j=JSON.parse(new TextDecoder().decode(await this.net('vt',u)));return this._t=j.tiles[0]}
 async vt(x,y){let b=await this.get('vt',`14/${x}/${y}`,async()=>(await this.tpl()).replace('{z}',14).replace('{x}',x).replace('{y}',y));if(!b||!b.byteLength)return null;const u=new Uint8Array(b);
  if(u[0]==31&&u[1]==139)b=await new Response(new Blob([b]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer();return new VectorTile(new Pbf(b))}
 async dem(x,y){const b=await this.get('dem',`13/${x}/${y}`,this.o.demUrl.replace('{z}',13).replace('{x}',x).replace('{y}',y));if(!b||!b.byteLength)return null;
  try{const i=await createImageBitmap(new Blob([b]),{colorSpaceConversion:'none',premultiplyAlpha:'none'}),c=document.createElement('canvas');c.width=c.height=256;const g=c.getContext('2d',{willReadFrequently:true});g.drawImage(i,0,0,256,256);const d=g.getImageData(0,0,256,256).data,o=new Float32Array(65536);for(let k=0;k<65536;k++)o[k]=d[k*4]*256+d[k*4+1]+d[k*4+2]/256-32768;return o}catch{return null}}
 async img(kind,key,url){const b=await this.get(kind,key,url);if(!b||!b.byteLength)return null;try{return await createImageBitmap(new Blob([b]),{imageOrientation:'flipY'})}catch{return null}}
}
/* ---- Kachel lesen ---- */
const area=r=>{let a=0;for(let i=0,n=r.length;i<n;i++){const p=r[i],q=r[(i+1)%n];a+=p[0]*q[1]-q[0]*p[1]}return a/2};
export {area};
export function readTile(t,geo,X,Y){const n=2**14,k=geo.S/n,ox=(X/n-geo.mx)*geo.S,oy=(geo.my-Y/n)*geo.S,out={bb:1,poly:[],line:[],bld:[],name:[],num:[],place:[],poi:[]};
 const each=(l,f)=>{const L=t.layers[l];if(!L)return;const e=k/L.extent;for(let i=0;i<L.length;i++){const q=L.feature(i),g=q.loadGeometry().map(r=>r.map(p=>[ox+p.x*e,oy-p.y*e]));f(q.properties,g,q.type)}};
 const rings=g=>{const o=[];let s=0;for(let r of g){const c=r.length>1&&Math.hypot(r[0][0]-r.at(-1)[0],r[0][1]-r.at(-1)[1])<.01?r.slice(0,-1):r;if(c.length<3)continue;const a=area(c);if(abs(a)<.5)continue;s||=Math.sign(a);if(Math.sign(a)==s)o.push([a<0?c.reverse():c]);else o.at(-1)?.push(a>0?c.reverse():c)}return o},abs=Math.abs;
 each('landuse',(p,g,y)=>y==3&&out.poly.push(['use',p.class,rings(g)]));each('landcover',(p,g,y)=>y==3&&out.poly.push(['cover',p.subclass=='park'||p.subclass=='garden'?'park':p.class,rings(g)]));
 each('water',(p,g,y)=>y==3&&p.brunnel!='tunnel'&&out.poly.push(['water',p.class,rings(g)]));each('waterway',(p,g,y)=>y==2&&p.brunnel!='tunnel'&&out.line.push(['stream',p,g]));
 each('transportation',(p,g,y)=>{if(y==3)out.poly.push(['plaza',p.class,rings(g)]);else if(y==2&&p.class!='ferry'&&!/construction/.test(p.class))out.line.push([p.class,p,g])});
 each('transportation_name',(p,g,y)=>y==2&&p.name&&out.name.push([p.name,p.class,g]));
 each('housenumber',(p,g)=>out.num.push([p.housenumber,g[0][0][0],g[0][0][1]]));
 each('place',(p,g)=>p.name&&out.place.push([p.name,g[0][0][0],g[0][0][1]]));each('poi',(p,g)=>p.name&&out.poi.push([p.name,g[0][0][0],g[0][0][1],p.class]));
 const T=k;each('building',(p,g,y)=>{if(y!=3||p.hide_3d)return;for(const r of rings(g)){let cx=0,cy=0;for(const q of r[0]){cx+=q[0];cy+=q[1]}cx/=r[0].length;cy/=r[0].length;if(cx<ox||cx>=ox+T||cy>oy||cy<=oy-T)continue;
  const a=area(r[0]),s=abs(sin(cx*12.9898+cy*78.233)*43758.5453)%1;let h=+p.render_height||5,est=0;if(h==5||h==4){est=1;h=a<55?3:a<130?7+s*4:a<600?12+floor(s*3)*3.1:13+floor(s*3)*3.1}out.bld.push({r,x:cx,y:cy,a,s,h:Math.min(h,320),m:+p.render_min_height||0,est,col:p.colour})}});
 return out}const{sin,floor}=Math;
/* ---- Strassennetz für Routen ---- */
export function graph(tiles){const key=(x,y)=>Math.round(x/1.2)+','+Math.round(y/1.2),N=[],K=new Map,seg=[],G=new Map,C=60;
 const node=(x,y)=>{const a=Math.round(x/1.2),b=Math.round(y/1.2);for(let i=-1;i<2;i++)for(let j=-1;j<2;j++){const v=K.get((a+i)+','+(b+j));if(v!==undefined&&Math.hypot(N[v].x-x,N[v].y-y)<1.3)return v}K.set(a+','+b,N.length);N.push({x,y,e:[]});return N.length-1};
 for(const t of tiles)for(const[c,p,g]of t.line){if(!/^(primary|secondary|tertiary|minor|service|track|path|trunk)$/.test(c)||/platform|corridor/.test(p.subclass||''))continue;const lv=p.brunnel||'';for(const l of g)for(let i=1;i<l.length;i++)if(Math.hypot(l[i][0]-l[i-1][0],l[i][1]-l[i-1][1])>.3)seg.push({a:l[i-1],b:l[i],lv,c,cut:[]})}
 seg.forEach((s,i)=>{const L=Math.hypot(s.b[0]-s.a[0],s.b[1]-s.a[1]),n=Math.ceil(L/C)+1,seen=new Set;for(let k=0;k<=n;k++)for(let o=0;o<4;o++){const q=floor((s.a[0]+(s.b[0]-s.a[0])*k/n+(o&1?2:-2))/C)+','+floor((s.a[1]+(s.b[1]-s.a[1])*k/n+(o&2?2:-2))/C);if(!seen.has(q)){seen.add(q);(G.get(q)||G.set(q,[]).get(q)).push(i)}}});
 for(const c of G.values())for(let i=0;i<c.length;i++)for(let j=i+1;j<c.length;j++){const s=seg[c[i]],t=seg[c[j]];for(const[u,v]of[[s,t],[t,s]]){const dx=v.b[0]-v.a[0],dy=v.b[1]-v.a[1],l=dx*dx+dy*dy;for(const p of[u.a,u.b]){const k=((p[0]-v.a[0])*dx+(p[1]-v.a[1])*dy)/l;if(k>0&&k<1&&Math.hypot(v.a[0]+dx*k-p[0],v.a[1]+dy*k-p[1])<1.3)v.cut.push([k,p])}}
  if(s.lv==t.lv){const r=[s.b[0]-s.a[0],s.b[1]-s.a[1]],q=[t.b[0]-t.a[0],t.b[1]-t.a[1]],d=r[0]*q[1]-r[1]*q[0];if(Math.abs(d)>1e-6){const w=[t.a[0]-s.a[0],t.a[1]-s.a[1]],a=(w[0]*q[1]-w[1]*q[0])/d,b=(w[0]*r[1]-w[1]*r[0])/d;if(a>0&&a<1&&b>0&&b<1){const p=[s.a[0]+r[0]*a,s.a[1]+r[1]*a];s.cut.push([a,p]);t.cut.push([b,p])}}}}
 for(const s of seg){const p=[[0,s.a],...s.cut,[1,s.b]].sort((a,b)=>a[0]-b[0]).map(q=>node(...q[1]));for(let i=1;i<p.length;i++){const a=p[i-1],b=p[i];if(a==b||N[a].e.some(e=>e[0]==b))continue;const l=Math.hypot(N[a].x-N[b].x,N[a].y-N[b].y);N[a].e.push([b,l]);N[b].e.push([a,l])}}
 // grösstes zusammenhängendes Netz
 const comp=new Int32Array(N.length).fill(-1);let best=-1,bs=0;for(let i=0,c=0;i<N.length;i++){if(comp[i]>=0)continue;const q=[i];comp[i]=c;for(let k=0;k<q.length;k++)for(const[e]of N[q[k]].e)if(comp[e]<0){comp[e]=c;q.push(e)}if(q.length>bs)bs=q.length,best=c;c++}
 const near=(x,y)=>{let b=-1,m=1e18;for(let i=0;i<N.length;i++)if(comp[i]==best){const d=(N[i].x-x)**2+(N[i].y-y)**2;if(d<m)m=d,b=i}return b};
 function path(a,b){const D=new Float64Array(N.length).fill(1e18),P=new Int32Array(N.length).fill(-1),H=[[0,a]];D[a]=0;const up=i=>{while(i){const p=i-1>>1;if(H[p][0]<=H[i][0])break;[H[p],H[i]]=[H[i],H[p]];i=p}},dn=()=>{let i=0;for(;;){let c=2*i+1;if(c>=H.length)break;if(c+1<H.length&&H[c+1][0]<H[c][0])c++;if(H[i][0]<=H[c][0])break;[H[c],H[i]]=[H[i],H[c]];i=c}};
  while(H.length){const[f,u]=H[0],l=H.pop();if(H.length){H[0]=l;dn()}if(u==b)break;if(f>D[u]+Math.hypot(N[u].x-N[b].x,N[u].y-N[b].y)+1e-6)continue;for(const[v,w]of N[u].e){const d=D[u]+w;if(d<D[v]){D[v]=d;P[v]=u;H.push([d+Math.hypot(N[v].x-N[b].x,N[v].y-N[b].y),v]);up(H.length-1)}}}
  if(D[b]>1e17)return null;const o=[];for(let c=b;c>=0;c=P[c])o.unshift(c);return o}
 return{N,near,path,ok:i=>comp[i]==best}}
