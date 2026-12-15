"""Prueba de assets/anuncios/script_propio.js en Chromium (Playwright), como lo instala MotorAnuncios.guionJs.

Replica la sustitución de la plantilla (clave, arranque, código) y lo inyecta con add_init_script, el equivalente de
addDocumentStartJavaScript. Uso, desde la raíz del proyecto:  python3 pruebas/scripts/probar_script_propio.py
"""
import json, re, sys, pathlib
from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
PLANTILLA = (RAIZ / "app/src/main/assets/anuncios/script_propio.js").read_text(encoding="utf-8")
URL = "https://ejemplo.test/"
HTML = "<!doctype html><html><head><title>t</title></head><body><div class='modal' style='position:fixed;inset:0'>Suscríbete</div><p id='p'>hola</p></body></html>"
RX = re.compile(r"@run-at\s+(\S+)")


def guion(codigo, instalado=True):
    """Igual que MotorAnuncios.guionJs para un solo script."""
    arranca = (RX.search(codigo[:3000]) or [None, None])[1] == "document-start" if RX.search(codigo[:3000]) else False
    clave = json.dumps("__optimoJs_" + str(abs(hash(codigo)))) if instalado else "''"
    return PLANTILLA.replace("__CLAVE__", clave).replace("__ARRANCAR__", "true" if arranca else "false").replace("__CODIGO__", codigo)


fallos = []
def ok(nombre, cond, extra=""):
    print(("OK   " if cond else "FALLO ") + nombre + (" " + str(extra) if (extra and not cond) else ""))
    if not cond:
        fallos.append(nombre)


def abrir(b, scripts, html=HTML, instalado=True):
    ctx = b.new_context()
    pg = ctx.new_page()
    consola = []
    pg.on("console", lambda m: consola.append(m.text))
    pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=html))
    for s in scripts:
        pg.add_init_script(guion(s, instalado))
    pg.goto(URL)
    return ctx, pg, consola


with sync_playwright() as pw:
    b = pw.chromium.launch()

    # 1. Quitar un modal (el caso de uso): por defecto espera a que exista el DOM.
    ctx, pg, _ = abrir(b, ["document.querySelector('.modal').remove();"])
    ok("quita el modal", pg.query_selector(".modal") is None)
    ctx.close()

    # 2. Arranque: por defecto después de leer el documento; con @run-at document-start, antes.
    sonda = "window.__r=(document.body?'con-body':'sin-body');"
    ctx, pg, _ = abrir(b, [sonda])
    ok("por defecto espera al DOM", pg.evaluate("window.__r") == "con-body", pg.evaluate("window.__r"))
    ctx.close()
    ctx, pg, _ = abrir(b, ["// ==UserScript==\n// @run-at document-start\n// ==/UserScript==\n" + sonda])
    ok("@run-at document-start corre antes del body", pg.evaluate("window.__r") == "sin-body", pg.evaluate("window.__r"))
    ctx.close()

    # 3. Sin duplicados al estar instalado dos veces (origen del padre y del subdominio).
    s = "window.__n=(window.__n||0)+1;"
    ctx, pg, _ = abrir(b, [s, s])
    ok("no se ejecuta dos veces", pg.evaluate("window.__n") == 1, pg.evaluate("window.__n"))
    ctx.close()
    # ...pero «Probar» (sin clave) sí se puede repetir.
    ctx, pg, _ = abrir(b, [s, s], instalado=False)
    ok("«Probar» se puede repetir", pg.evaluate("window.__n") == 2, pg.evaluate("window.__n"))
    ctx.close()

    # 4. GM_*: valores que persisten al recargar, listado, borrado, estilo.
    codigo = ("var v=GM_getValue('veces',0); GM_setValue('veces',v+1); GM_setValue('obj',{a:[1,2]});"
              "window.__v=v; window.__lista=GM_listValues().sort().join(',');"
              "GM_addStyle('#p{color:rgb(1,2,3)}'); window.__estilo=getComputedStyle(document.getElementById('p')).color;"
              "GM.getValue('obj').then(function(o){ window.__obj=JSON.stringify(o); });")
    ctx, pg, _ = abrir(b, [codigo])
    ok("GM_getValue valor inicial", pg.evaluate("window.__v") == 0)
    ok("GM_listValues", pg.evaluate("window.__lista") == "obj,veces", pg.evaluate("window.__lista"))
    ok("GM_addStyle aplica", pg.evaluate("window.__estilo") == "rgb(1, 2, 3)", pg.evaluate("window.__estilo"))
    pg.wait_for_timeout(50)
    ok("GM.getValue (promesa) y JSON", pg.evaluate("window.__obj") == '{"a":[1,2]}', pg.evaluate("window.__obj"))
    pg.reload()
    ok("GM_setValue persiste al recargar", pg.evaluate("window.__v") == 1, pg.evaluate("window.__v"))
    ctx.close()
    ctx, pg, _ = abrir(b, ["GM_setValue('x',1);GM_deleteValue('x');window.__x=GM_getValue('x','por-defecto');"])
    ok("GM_deleteValue", pg.evaluate("window.__x") == "por-defecto")
    ctx.close()

    # 5. Un error en el script no rompe la página ni los demás, y se ve en la consola.
    ctx, pg, cons = abrir(b, ["window.__antes=1; noExiste(); window.__despues=1;", "window.__otro=1;"])
    ok("error de ejecución: el resto sigue", pg.evaluate("window.__antes") == 1 and pg.evaluate("window.__despues") is None and pg.evaluate("window.__otro") == 1)
    ok("error de ejecución: sale en la consola", any("script propio" in c for c in cons), cons)
    ok("la página sigue viva", pg.query_selector("#p") is not None)
    ctx.close()

    # 6. «return» en lo alto del script (comodidad) y variables propias sin chocar con las del shim.
    ctx, pg, _ = abrir(b, ["window.__a=1; if(true) return; window.__b=1;"])
    ok("return en lo alto", pg.evaluate("window.__a") == 1 and pg.evaluate("window.__b") is None)
    ctx.close()
    ctx, pg, _ = abrir(b, ["function GM_log(){ window.__mio=1; } const GM_info=5; GM_log(); window.__i=GM_info;"])
    ok("el usuario puede redefinir GM_*", pg.evaluate("window.__mio") == 1 and pg.evaluate("window.__i") == 5)
    ctx.close()

    # 7. Solo en la ventana principal.
    html_if = "<!doctype html><body><iframe id='f' srcdoc='<p>dentro</p>'></iframe></body>"
    ctx, pg, _ = abrir(b, ["window.__hola=location.href.slice(0,5);"], html=html_if)
    pg.wait_for_timeout(100)
    en_marco = pg.frames[1].evaluate("window.__hola") if len(pg.frames) > 1 else "sin-marco"
    ok("no corre en iframes", en_marco is None, en_marco)
    ok("sí corre en la principal", pg.evaluate("window.__hola") == "https", pg.evaluate("window.__hola"))
    ctx.close()

    # 8. Comprobación de sintaxis de «Probar» (la misma expresión que MotorAnuncios.probarJs).
    ctx = b.new_context(); pg = ctx.new_page(); pg.goto("about:blank")
    chk = "(function(){try{new Function(%s);return 'ok';}catch(e){return (e instanceof EvalError)?'ok':String(e&&e.message||e);}})()"
    ok("sintaxis correcta", pg.evaluate(chk % json.dumps("var a=1; return a;")) == "ok")
    r = pg.evaluate(chk % json.dumps("var a = ;"))
    ok("sintaxis incorrecta devuelve mensaje", r != "ok" and len(r) > 3, r)
    ctx.close()

    b.close()

print("\n%d fallos" % len(fallos) if fallos else "\nTodo OK")
sys.exit(1 if fallos else 0)
