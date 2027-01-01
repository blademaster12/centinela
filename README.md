# Centinela

App Android que revisa la seguridad del propio móvil. En Kotlin, sin librerías externas, Android 9 o superior.

## Qué comprueba

| Parte | Cómo | Límite |
|---|---|---|
| Parches | Fecha instalada frente a la lista pública de fallos de Android (OSV) | La fecha la declara el fabricante |
| Kernel | Número de versión frente al publicado para su rama | Ir por detrás es "posible riesgo", no prueba de fallo |
| Arranque | Certificado del chip de seguridad, verificado hasta la raíz de Google | En un sistema ya comprometido, el resultado se puede falsear |
| Ajustes | Bloqueo, cifrado, depuración, certificados añadidos | Algunos móviles no dejan leerlo todo |
| Apps | Nombre, firma y archivo frente a listas públicas; permisos delicados | No ve el spyware metido en el sistema |
| USB y reinicios | Servicio que apunta conexiones USB, teclados y ratones que se conecten, arranques e instalaciones, también antes del primer desbloqueo | No sabe qué equipo se conectó. No ve concentradores USB ni cargadores sin datos |

**No demuestra que un móvil esté limpio.** Para un análisis a fondo, usa [MVT](https://mvt.re) o pide ayuda a una organización especializada.

## Conexiones

Para analizar, solo dos, y se pueden apagar: `android-api.osv.dev` (fallos publicados) y `android.googleapis.com` (certificados revocados). No envía datos tuyos, pero esos servidores ven tu IP, tu versión de Android y que se consulta esa lista.
Aparte, Android puede pedir por su cuenta a Google el certificado del chip.

Además, para actualizarse se conecta a `github.com` y a su almacén de archivos (`release-assets.githubusercontent.com`) una vez al día y cuando se pulsa «Buscar actualización». Lo diario se apaga en la pantalla Versión.

## Actualizaciones

La app busca sola una vez al día la última versión publicada en **Releases**, comprueba su huella y su firma y la instala cuando no se está usando. Desde Android 12 no hay que confirmar; en los anteriores, avisa y se confirma. En el móvil hay que darle una vez permiso para instalar apps. Aquí hacen falta dos cosas:

1. La **firma fija** (más abajo). Sin ella no se publica ninguna versión.
2. Que el repositorio sea **público**. Si es privado, la app no puede ver las versiones sin llevar dentro una clave, y cualquiera podría sacarla del APK.

**Cada cambio que llega a `main` publica una versión nueva y se instala solo en los móviles.** Quien pueda escribir en este repositorio decide qué se instala: activa la verificación en dos pasos en GitHub. El número sale del contador de ejecuciones de GitHub: si se recrea el repositorio o se cambia el nombre del archivo `apk.yml`, vuelve a 1. En ese caso, sube `BASE` en `apk.yml` por encima de la última versión publicada para que los móviles vean las nuevas.

## Sacar el APK

1. Crea un repositorio en GitHub y sube **el contenido** de esta carpeta: `README.md` debe quedar en la raíz, no dentro de otra carpeta.
2. Comprueba que ha subido la carpeta `.github`. Está oculta en muchos sistemas y es la que compila. Lo más seguro es usar git:

   ```sh
   git init -b main && git add -A && git commit -m "Centinela"
   git remote add origin https://github.com/TU_USUARIO/TU_REPO.git && git push -u origin main
   ```

3. Abre **Actions**, entra en la última ejecución y baja **Centinela**. Es un zip con el APK dentro.
4. Pásalo al móvil y ábrelo. Android pedirá permiso para instalar apps de esa fuente: quítaselo después.

### Firma propia (para poder actualizar)

Sin esto, cada APK lleva una firma distinta y hay que desinstalar el anterior. En un ordenador con Java:

```sh
keytool -genkeypair -storetype PKCS12 -keystore firma.p12 -alias centinela -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Centinela"
base64 -w0 firma.p12        # Linux
base64 -i firma.p12         # macOS
```

En Windows, con PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\firma.p12"))`

En el repositorio, **Settings > Secrets and variables > Actions**, crea `ALMACEN_BASE64` con ese texto y `CLAVE` con la contraseña. Guarda `firma.p12` fuera del repositorio.

## Actualizar las listas

```sh
pip install pyyaml
python3 herramientas/actualizar_listas.py
```

Y sube el cambio para que se compile. La app avisa cuando las listas pasan de 90 días; volver a compilar sin ejecutar esto no las renueva.

## Fuentes

- Stalkerware: [Echap](https://github.com/AssoEchap/stalkerware-indicators), licencia CC-BY 4.0.
- Spyware: [MVT](https://github.com/mvt-project/mvt-indicators), licencia MIT, y [Amnistía Internacional](https://github.com/AmnestyTech/investigations), CC-BY 2.0. Las listas se han convertido a un solo archivo.
- Raíces de Google y cadenas de prueba: [android/keyattestation](https://github.com/android/keyattestation), Apache 2.0.
- Letra: [Archivo](https://github.com/Omnibus-Type/Archivo), OFL 1.1.
