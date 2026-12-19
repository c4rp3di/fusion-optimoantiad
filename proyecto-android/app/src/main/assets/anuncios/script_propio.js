(function(){
  // Plantilla de cada script propio. MotorAnuncios sustituye las marcas de doble guion bajo en mayúsculas (clave, nombre, páginas, arranque, forzar y código).
  // Solo en la ventana principal. GM_xmlhttpRequest pasa por la app (solo a los dominios de @connect, nunca a la red local).
  if(window.top!==window) return;
  var CLAVE=__CLAVE__;
  if(CLAVE){ if(window[CLAVE]) return; window[CLAVE]=1; }
  var NOMBRE=__NOMBRE__;
  var PAT={m:__MATCH__,i:__INCLUDE__,x:__EXCLUDE__};
  var ARRANQUE=__ARRANQUE__;
  var FORZAR=__FORZAR__;
  var FUENTE=__FUENTE__;
  var TOKEN=__TOKEN__;
  var ETQ='[Optimo · '+NOMBRE+']';

  // ---- estado visible desde las herramientas de desarrollo (pestaña Script): espera / ok / error / omitido
  var ME={s:'espera',c:0,e:'',m:[],f:[]};
  try{
    var SIM=Symbol.for('optimo.scripts'), H=window[SIM];
    if(!H){ H={}; Object.defineProperty(window,SIM,{value:H,enumerable:false,configurable:true}); }
    H[CLAVE||('probar:'+NOMBRE)]=ME;
  }catch(e){}
  // «Recargar sin scripts»: una marca de unos segundos en sessionStorage hace que se omita (salvo en «Probar»).
  try{
    var sin=window.sessionStorage.getItem('__optimo_sin');
    if(!FORZAR&&sin&&(Date.now()-(+sin))<8000){ ME.s='omitido'; return; }
  }catch(e){}
  window.addEventListener('error',function(ev){
    try{ if(ev&&ev.filename&&ev.filename.indexOf(FUENTE)>=0){ ME.s='error'; ME.e=String(ev.message||'error').slice(0,300); } }catch(x){}
  });

  // ---- ¿Se ejecuta en esta página? (@match, @include, @exclude; sin ellos, en todo el sitio)
  function esc(s){ return s.replace(/[.+?^${}()|[\]\\*]/g,'\\$&'); }
  function reMatch(p){
    if(p==='<all_urls>') return /^https?:\/\//i;
    var m=/^(\*|https?):\/\/([^\/]+)(\/.*)?$/i.exec(p); if(!m) return null;
    var sch=m[1]==='*'?'https?':m[1].toLowerCase(), h=m[2], ruta=m[3]||'/';
    var hre;
    if(h==='*') hre='[^\/:]+';
    else if(h.indexOf('*.')===0) hre='(?:[^\/:]+\\.)?'+esc(h.slice(2));
    else hre=esc(h).replace(/\\\*/g,'[^\/:]*');
    if(h.indexOf(':')<0) hre+='(?::\\d+)?';
    return new RegExp('^'+sch+':\\/\\/'+hre+esc(ruta).replace(/\\\*/g,'.*')+'$','i');
  }
  function reGlob(g){
    var r=/^\/(.+)\/([a-z]*)$/.exec(g);
    if(r){ try{ return new RegExp(r[1],r[2]); }catch(e){ return null; } }
    if(g==='*') return /^https?:\/\//i;
    return new RegExp('^'+esc(g).replace(/\\\*/g,'.*')+'$','i');
  }
  function compilar(lista,f){ var o=[]; for(var i=0;i<lista.length;i++){ try{ var r=f(lista[i]); if(r) o.push(r); }catch(e){} } return o; }
  var RM=compilar(PAT.m,reMatch).concat(compilar(PAT.i,reGlob)), RX=compilar(PAT.x,reGlob);
  var TIENE=(PAT.m.length+PAT.i.length+PAT.x.length)>0;
  function coincide(){
    if(FORZAR||!TIENE) return true;
    var u=location.protocol+'//'+location.host+location.pathname+location.search, ok=false, i;
    if(PAT.m.length+PAT.i.length===0) ok=true;
    for(i=0;i<RM.length&&!ok;i++) if(RM[i].test(u)) ok=true;
    for(i=0;i<RX.length&&ok;i++) if(RX[i].test(u)||RX[i].test(u+location.hash)) ok=false;
    return ok;
  }

  // ---- mini API de Tampermonkey (sin red)
  var K='__optimo_gm:'+location.hostname+':';
  function ls(){ try{ return window.localStorage; }catch(e){ return null; } }
  function GM_getValue(k,d){
    var s=ls(); if(!s) return d;
    try{ var v=s.getItem(K+k); return v===null?d:JSON.parse(v); }catch(e){ return d; }
  }
  function GM_setValue(k,v){ var s=ls(); if(!s) return; try{ s.setItem(K+k,JSON.stringify(v)); }catch(e){} }
  function GM_deleteValue(k){ var s=ls(); if(!s) return; try{ s.removeItem(K+k); }catch(e){} }
  function GM_listValues(){
    var s=ls(), r=[]; if(!s) return r;
    try{ for(var i=0;i<s.length;i++){ var n=s.key(i); if(n&&n.indexOf(K)===0) r.push(n.slice(K.length)); } }catch(e){}
    return r;
  }
  function GM_addStyle(css){
    var st=document.createElement('style'); st.textContent=css;
    var r=document.head||document.documentElement;
    if(r) r.appendChild(st);
    return st;
  }
  function GM_log(){ try{ console.log.apply(console,[ETQ].concat([].slice.call(arguments))); }catch(e){} }
  // Comandos de menú: los nombres se ven en la pestaña Script y la app los lanza desde ahí (la página no recibe nada de la app).
  function GM_registerMenuCommand(nombre,fn){
    if(typeof fn!=='function'||ME.m.length>=20) return 0;
    ME.m.push(String(nombre).slice(0,60)); ME.f.push(fn); return ME.m.length;
  }
  function GM_unregisterMenuCommand(id){ var i=(+id)-1; if(ME.f[i]){ ME.f[i]=null; ME.m[i]=''; } }
  function noDisponible(n){ return function(){ throw new Error(n+' no está disponible en Optimo'); }; }

  // ---- red: GM_xmlhttpRequest. Un único puente por página (se guarda sin enumerar y congelado); la app comprueba @connect y el token.
  var HUB=null;
  try{
    var SX=Symbol.for('optimo.xhr'); HUB=window[SX]||null;
    if(!HUB){
      var P0=window.__optimoXhr;
      if(P0&&typeof P0.postMessage==='function'){
        var pend={};
        HUB={ enviar:function(msg,cb){
          pend[msg.id]=cb;
          try{ P0.postMessage(JSON.stringify(msg)); }catch(e){ delete pend[msg.id]; cb({error:'el canal de red se cerró'}); }
        } };
        P0.addEventListener('message',function(ev){
          var d; try{ d=JSON.parse(ev.data); }catch(e){ return; }
          var cb=d&&pend[d.id]; if(!cb) return; delete pend[d.id]; cb(d);
        });
        Object.freeze(HUB);
        Object.defineProperty(window,SX,{value:HUB,enumerable:false});
        try{ delete window.__optimoXhr; }catch(e){}
      }
    }
  }catch(e){}
  function llamar(f,a){ if(typeof f==='function'){ try{ f(a); }catch(e){ try{ console.error(ETQ,e); }catch(x){} } } }
  function GM_xmlhttpRequest(d){
    d=d||{};
    var ctl={ abort:function(){ ctl.x=1; } };
    function error(msg,tiempo){ setTimeout(function(){ var e={error:msg,status:0,readyState:4}; llamar(tiempo?d.ontimeout:d.onerror,e); llamar(d.onloadend,e); },0); return ctl; }
    if(!HUB) return error('Sin canal de red en esta pestaña: el script necesita @grant GM_xmlhttpRequest y @connect, y la página debe abrirse de nuevo (pestaña nueva) tras instalarlo.');
    var tipo=String(d.responseType||'').toLowerCase();
    if(tipo&&tipo!=='text'&&tipo!=='json') return error('Optimo solo admite responseType text o json');
    var dato=d.data;
    if(dato!=null&&typeof dato==='object'){ if(typeof URLSearchParams!=='undefined'&&dato instanceof URLSearchParams) dato=dato.toString(); else return error('Optimo solo admite texto en «data»'); }
    var h={}; try{ if(d.headers) for(var k in d.headers) h[String(k)]=String(d.headers[k]); }catch(e){}
    var msg={ id:(Math.random().toString(36).slice(2)+Math.random().toString(36).slice(2)+(++SEQ)), t:TOKEN,
      m:String(d.method||'GET').toUpperCase(), u:String(d.url||''), h:h, d:dato==null?null:String(dato), to:+d.timeout||0 };
    HUB.enviar(msg,function(r){
      if(ctl.x){ llamar(d.onabort,{}); return; }
      if(r.error){ var e={error:r.error,status:0,readyState:4}; llamar(r.error==='timeout'?d.ontimeout:d.onerror,e); llamar(d.onloadend,e); return; }
      var resp={ status:r.status, statusText:r.statusText, readyState:4, responseHeaders:r.headers, finalUrl:r.url, responseText:r.text, response:r.text, context:d.context };
      if(tipo==='json'){ try{ resp.response=JSON.parse(r.text); }catch(e){ resp.response=null; } }
      llamar(d.onload,resp); llamar(d.onloadend,resp);
    });
    return ctl;
  }
  var SEQ=0;
  function xmlHttpRequestP(d){
    return new Promise(function(ok,ko){
      var c={}; for(var k in (d||{})) c[k]=d[k];
      c.onload=function(r){ ok(r); }; c.onerror=function(r){ ko(r); }; c.ontimeout=function(r){ ko(r); };
      GM_xmlhttpRequest(c);
    });
  }
  var GM_download=noDisponible('GM_download'), GM_openInTab=noDisponible('GM_openInTab'),
      GM_notification=noDisponible('GM_notification'), GM_setClipboard=noDisponible('GM_setClipboard'),
      GM_getResourceText=noDisponible('GM_getResourceText'), GM_getResourceURL=noDisponible('GM_getResourceURL');
  var GM_info={ scriptHandler:'Optimo', version:'1', script:{ name:NOMBRE, namespace:'optimo' } };
  var GM={
    getValue:function(k,d){ return Promise.resolve(GM_getValue(k,d)); },
    setValue:function(k,v){ return Promise.resolve(GM_setValue(k,v)); },
    deleteValue:function(k){ return Promise.resolve(GM_deleteValue(k)); },
    listValues:function(){ return Promise.resolve(GM_listValues()); },
    addStyle:function(c){ return Promise.resolve(GM_addStyle(c)); },
    registerMenuCommand:GM_registerMenuCommand,
    xmlHttpRequest:xmlHttpRequestP, openInTab:noDisponible('GM.openInTab'),
    notification:noDisponible('GM.notification'), setClipboard:noDisponible('GM.setClipboard'),
    log:GM_log, info:GM_info
  };
  var unsafeWindow=window;

  // ---- ejecución
  function ejecutar(){
    ME.c++; if(ME.s!=='error') ME.s='ok';
    try{
__CODIGO__
    }catch(e){ ME.s='error'; ME.e=String(e&&e.message||e).slice(0,300); try{ console.error(ETQ,e); }catch(x){} }
  }
  function arrancar(){
    if(ARRANQUE==='start'||(ARRANQUE!=='body'&&document.readyState!=='loading')) { ejecutar(); return; }
    if(ARRANQUE==='body'){
      if(document.body){ ejecutar(); return; }
      var mo=new MutationObserver(function(){ if(document.body){ mo.disconnect(); ejecutar(); } });
      mo.observe(document,{childList:true,subtree:true});
      return;
    }
    document.addEventListener('DOMContentLoaded',ejecutar,{once:true});
  }
  var hecho=false;
  function intentar(){
    if(hecho) return true;
    if(!coincide()) return false;
    hecho=true; arrancar(); return true;
  }
  if(!intentar()){
    // Webs que cambian de dirección sin recargar: se vuelve a comprobar cuando cambia la URL.
    var tic=function(){ setTimeout(intentar,0); };
    ['pushState','replaceState'].forEach(function(n){
      var o=history[n];
      history[n]=function(){ var r=o.apply(this,arguments); tic(); return r; };
    });
    window.addEventListener('popstate',tic);
    window.addEventListener('hashchange',tic);
  }
})();
