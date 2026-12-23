(function(){var e=document.activeElement;while(e&&e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;
if(!e||e.tagName!=='INPUT'||e.value||e.readOnly||e.disabled||!/^(email|text|)$/i.test(e.getAttribute('type')||''))return false;
var l=e.labels?[].map.call(e.labels,function(x){return x.textContent}).join(' '):'';
var d=[e.type,e.name,e.id,e.autocomplete,e.placeholder,e.getAttribute('aria-label'),l].join(' ').toLowerCase();
if(!/e-?mail|correo/.test(d))return false;
var f=e.form||e.getRootNode();
var claves=[].filter.call(f.querySelectorAll('input[type=password]'),function(p){return p.offsetParent!==null&&p.autocomplete!=='new-password'});
return claves.length!==1})()
