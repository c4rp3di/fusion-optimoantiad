(function(){var e=document.activeElement;if(!e||e.tagName!=='INPUT'||e.value||e.readOnly||e.disabled)return false;
var d=(e.type+' '+e.name+' '+e.id+' '+e.autocomplete+' '+e.placeholder).toLowerCase();
if(!/e-?mail|correo/.test(d))return false;
var f=e.form||document.body;
if(f.querySelector('[autocomplete="new-password"]')||f.querySelectorAll('input[type=password]').length>1)return true;
var b=[].map.call(f.querySelectorAll('button,[type=submit]'),function(x){return x.innerText||x.value}).join(' ');
return /regist|sign.?up|crear.{0,6}cuenta|create.{0,6}account|join|únete/i.test(location.pathname+' '+document.title+' '+b)})()
