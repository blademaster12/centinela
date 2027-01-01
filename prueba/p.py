import subprocess,sys,time,re,os
API=sys.argv[1];D=f'salida/{API}';os.makedirs(D,exist_ok=True)
P='es.centinela.movil'
def sh(*a,t=90):
    try: return subprocess.run(['adb',*a],capture_output=True,timeout=t).stdout
    except subprocess.TimeoutExpired: return b''
def s(c,t=90): return sh('shell',c,t=t).decode(errors='replace')
k=0;ult=(0,0)
def ir(p): s(f'am start -n {P}/.{p}');time.sleep(5)
def foto(n):
    global k;k+=1
    open(f'{D}/{k:02d}-{n}.png','wb').write(sh('exec-out','screencap','-p'))
def arbol():
    for _ in range(4):
        s('uiautomator dump /sdcard/v.xml'); x=s('cat /sdcard/v.xml')
        if '<node' in x: return x
        time.sleep(2)
    return ''
def toca(t,exacto=True,baja=6):
    for _ in range(baja):
        x=arbol()
        for m in re.finditer(r'text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x):
            if (m[1]==t) if exacto else (t in m[1]):
                a,b,c,d=map(int,m.groups()[1:])
                if d-b<8: continue
                global ult;ult=((a+c)//2,(b+d)//2);s('input tap %d %d'%ult);time.sleep(2);return True
        s('input swipe 500 1500 500 700 400');time.sleep(1)
    print('NO ENCUENTRO',t);return False
def atras(): s('input keyevent 4');time.sleep(2)
def abre(): s(f'am start -n {P}/.Pantalla');time.sleep(4)
def baja(): s('input swipe 500 1700 500 500 300');time.sleep(1.5)
sh('root');time.sleep(5);sh('wait-for-device')
s('settings put secure immersive_mode_confirmations confirmed');s('locksettings set-disabled true');s('input keyevent 82')
sh('install','-r','-t','e.apk',t=300)
s('pm grant es.centinela.movil android.permission.POST_NOTIFICATIONS')
abre();foto('inicio-vacio')
time.sleep(3);toca('Más');time.sleep(2);foto('mas');atras()
toca('Permisos');time.sleep(5);foto('permisos');toca('Micrófono');time.sleep(5);foto('microfono');toca('Ver cuáles');foto('microfono-sistema')
atras();atras();abre()
toca('Vigilancia');foto('vig-apagada');toca('Encender vigilancia');time.sleep(3);foto('vig-encendida')
h=int(time.time()*1000)
for i,(t,d) in enumerate((('USB_DATOS','Con depuración USB activa'),('TECLADO','«Logitech K400»'))):
    linea='{"h":%d,"t":"%s","b":true,"d":"%s"}'%(h-7200000*(i+1),t,d)
    open('l','a').write(linea+'\n')
sh('push','l','/data/local/tmp/l');F=f'/data/user_de/0/{P}/files/registro.jsonl'
s(f'cat /data/local/tmp/l >> {F}');time.sleep(4);foto('vig-avisos');baja();foto('vig-avisos-abajo')
abre();s('input swipe 500 700 500 1700 300')
toca('Era yo');foto('confirma');toca('Sí, era yo',baja=1) or toca('SÍ, ERA YO',baja=1);foto('era-yo');toca('No fui yo');foto('no-fui-yo');toca('Cerrar',baja=1) or toca('CERRAR',baja=1);foto('alerta')
s('am force-stop '+P);abre()
x=arbol();toca('Analizar')
for i in range(9): foto('escaneo')
time.sleep(15);foto('resultado');baja();foto('resultado2');baja();baja();foto('resultado3')
atras();time.sleep(2);foto('inicio-hecho');toca('Ver resultado');toca('Poner un bloqueo');foto('ajuste');atras();time.sleep(2);atras();time.sleep(2);foto('tras-ajuste');abre()
for c in ('Ajustes','Parches','Apps','Kernel','Arranque','USB'):
    toca(c);foto('capa-'+c);atras()

# descarga lenta desde este ordenador
import http.server,threading
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self,*a): pass
    def do_GET(self):
        d=open('version.json' if self.path.endswith('.json') else 'nueva.apk','rb').read()
        self.send_response(200);self.send_header('Content-Length',str(len(d)));self.end_headers()
        if self.path.endswith('.json'): time.sleep(4);self.wfile.write(d);return
        try:
            for i in range(0,len(d),16384): self.wfile.write(d[i:i+16384]);time.sleep(.22)
        except OSError: pass
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0',8000),H).serve_forever,daemon=True).start()
s('appops set '+P+' REQUEST_INSTALL_PACKAGES allow')
toca('Versión');toca('Buscar actualización');foto('v-buscando');time.sleep(8);foto('v-bajando');time.sleep(6);foto('v-bajando2')
s('input tap %d %d'%ult);time.sleep(2);foto('v-cancelada')
toca('Buscar actualización');time.sleep(75);foto('v-instalar');toca('Update',baja=1) or toca('INSTALL',baja=1) or toca('Install',baja=1);time.sleep(12);print(s('dumpsys package '+P+' | grep versionName'));abre();toca('Versión');foto('v-nueva');toca('Volver')
# letra al 200 %
s('settings put system font_scale 2.0');time.sleep(4);abre();foto('grande-inicio');baja();foto('grande-inicio2');baja();foto('grande-inicio3')
s('input swipe 500 500 500 1900 200');s('input swipe 500 500 500 1900 200')
toca('Ajustes');foto('grande-capa');atras()
toca('Vigilancia');foto('grande-vig');atras();ir('PantallaPermisos');foto('grande-permisos');atras()
s('settings put system font_scale 1.0');time.sleep(3)
# pantalla pequeña
s('wm size 720x1280');s('wm density 320');time.sleep(4);abre();foto('peque-inicio');toca('Permisos');time.sleep(4);foto('peque-permisos');atras()
s('wm size reset');s('wm density reset');time.sleep(3)
# girado
abre();s('settings put system accelerometer_rotation 0');s('settings put system user_rotation 1');time.sleep(4);foto('girado-inicio');baja()
s('settings put system user_rotation 0');time.sleep(3);foto('vuelta')
s('input keyevent 3');time.sleep(2);foto('escritorio')
print(s('logcat -d -b crash')[-6000:]);print(s('dumpsys activity processes '+P)[:300])
