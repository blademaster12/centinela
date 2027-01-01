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
import http.server,threading
pedidos=[];rota=False
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self,*a): pass
    def do_GET(self):
        d=open('version.json' if self.path.endswith('.json') else 'nueva.apk','rb').read()
        pedidos.append(self.path)
        if rota and self.path.endswith('.json'): d=re.sub(rb'"sha256":"..',b'"sha256":"00',d)
        self.send_response(200);self.send_header('Content-Length',str(len(d)));self.end_headers()
        if self.path.endswith('.json'): self.wfile.write(d);return
        try:
            for i in range(0,len(d),16384): self.wfile.write(d[i:i+16384]);time.sleep(.05)
        except OSError: pass
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0',8000),H).serve_forever,daemon=True).start()

def version(): return s('dumpsys package '+P+' | grep versionName').strip()
def trabajo(): print('job',s('cmd jobscheduler run -f '+P+' 7').strip())
def cortina(n): s('cmd statusbar expand-notifications');time.sleep(3);foto(n);s('cmd statusbar collapse');time.sleep(1)
abre();toca('Vigilancia');toca('Encender vigilancia');time.sleep(3)
print('programado',s('dumpsys jobscheduler '+P+' | grep -m3 -iE "PERIODIC|PERSISTED|JOB #"'))
ir('PantallaVersion');foto('v-sin-permiso');baja();foto('v-sin-permiso-abajo')
s('input keyevent 3');trabajo();time.sleep(8);cortina('aviso-falta-permiso');ir('Pantalla --activity-clear-top');foto('inicio-hay-nueva')
s('appops set '+P+' REQUEST_INSTALL_PACKAGES allow')
if int(API)>=31:
    rota=True;s('input keyevent 3');time.sleep(2);pedidos.clear();trabajo();time.sleep(12);trabajo();time.sleep(8);print('ROTA',version(),pedidos);cortina('aviso-rota');ir('PantallaVersion');foto('v-rota');rota=False
    s(f'pm revoke {P} android.permission.POST_NOTIFICATIONS');ir('PantallaVersion');baja();foto('v-sin-avisos');s(f'pm grant {P} android.permission.POST_NOTIFICATIONS')
    s(f'rm /data/data/{P}/shared_prefs/novedades.xml');s('am force-stop '+P);ir('Pantalla');s('input keyevent 3');time.sleep(2)
print('1 antes',version());trabajo();time.sleep(25);print('2 con la app delante',version())
ir('PantallaVersion');foto('v-app-delante');baja();foto('v-con-permiso')
s('input keyevent 3');time.sleep(2);trabajo();time.sleep(40);print('3 en segundo plano',version());cortina('aviso-tras-instalar')
print('vigilancia',s('dumpsys activity services '+P+' | grep -c "ServiceRecord.*Vigilancia"').strip())
if int(API)<31:
    s('cmd statusbar expand-notifications');time.sleep(2);toca('Centinela 0.1.'+str(__import__('json').load(open('version.json'))['codigo'])+' está lista',baja=1);time.sleep(45);foto('tras-tocar-aviso')
    toca('INSTALL',baja=1) or toca('Install',baja=1);time.sleep(15);print('4 confirmada',version())
ir('PantallaVersion');foto('v-final');trabajo();time.sleep(8);foto('v-al-dia')
print('registro',s(f'cat /data/user_de/0/{P}/files/registro.jsonl'))
print(s('logcat -d -b crash')[-5000:])
