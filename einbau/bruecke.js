// Fernsteuerung per iframe. Aktiv nur mit ?eltern=<Adresse des anderen Tools>, z. B. index.html?eltern=http://localhost:3000
{const o=new URLSearchParams(location.search).get('eltern'),g=document.getElementById('geo');
if(o&&window.parent!==window){
 addEventListener('message',async e=>{if(e.origin!==o||e.source!==parent||e.data?.ziel!=='geo3d')return;const f=g[e.data.befehl];if(!['ansicht','basiskarte','abstand','fotoanteil','ebene','position','positionVerloren','personen','luftraum','geheZu','suche','route','routeAbspielen','routeLoeschen','netz','regionSpeichern','meldung','status'].includes(e.data.befehl))return;const r=await f.apply(g,e.data.werte||[]);parent.postMessage({quelle:'geo3d',antwort:e.data.nr,ergebnis:r},o)});
 for(const n of['bereit','geladen','auswahl','klick','route','ansicht','netz','fehler','drohne'])g.addEventListener('geo3d-'+n,e=>parent.postMessage({quelle:'geo3d',ereignis:n,daten:e.detail},o))}}
