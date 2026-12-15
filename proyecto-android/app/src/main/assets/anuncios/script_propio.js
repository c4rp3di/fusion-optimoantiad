(function(){
  // Plantilla del «Script propio» de un sitio. MotorAnuncios sustituye las tres marcas de doble guion bajo (clave, arranque y código).
  // Solo en la ventana principal. Sin red: no hay GM_xmlhttpRequest ni @require.
  if(window.top!==window) return;
  var CLAVE=__CLAVE__;
  if(CLAVE){ if(window[CLAVE]) return; window[CLAVE]=1; }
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
  function GM_log(){ try{ console.log.apply(console,['[Optimo · script propio]'].concat([].slice.call(arguments))); }catch(e){} }
  var GM_info={ scriptHandler:'Optimo', version:'1', script:{ name:'Script propio', namespace:'optimo' } };
  var GM={
    getValue:function(k,d){ return Promise.resolve(GM_getValue(k,d)); },
    setValue:function(k,v){ return Promise.resolve(GM_setValue(k,v)); },
    deleteValue:function(k){ return Promise.resolve(GM_deleteValue(k)); },
    listValues:function(){ return Promise.resolve(GM_listValues()); },
    addStyle:function(c){ return Promise.resolve(GM_addStyle(c)); },
    log:GM_log, info:GM_info
  };
  var unsafeWindow=window;
  function ejecutar(){
    try{
__CODIGO__
    }catch(e){ try{ console.error('[Optimo · script propio]',e); }catch(x){} }
  }
  if(__ARRANCAR__||document.readyState!=='loading') ejecutar();
  else document.addEventListener('DOMContentLoaded',ejecutar,{once:true});
})();
