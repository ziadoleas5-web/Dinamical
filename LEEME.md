# Dynamical — cómo meterla en tu Redmi Note 9 Pro

## 1. Instalar Android Studio (una sola vez)
Descárgalo gratis de developer.android.com/studio e instálalo con las opciones por defecto.

## 2. Abrir el proyecto
1. Descomprime `Dynamical.zip`.
2. En Android Studio: **Open** → elige la carpeta `Dynamical`.
3. Espera a que termine "Gradle sync" (la primera vez tarda unos minutos y descarga cosas).
   Si te ofrece actualizar algo (AGP / Gradle), puedes aceptar.

## 3. Preparar el móvil
1. Ajustes → Sobre el teléfono → toca 7 veces **Versión de MIUI** (activa Opciones de desarrollador).
2. Ajustes → Ajustes adicionales → Opciones de desarrollador:
   - **Depuración USB**: activada
   - **Instalar vía USB**: activada (Xiaomi pide iniciar sesión en tu cuenta Mi)
3. Conecta el móvil por cable y acepta el aviso "¿Permitir depuración USB?".

## 4. Instalar
Arriba en Android Studio elige tu Redmi y pulsa el botón ▶ (Run). La app se instala y se abre.

### Alternativa: sacar un .apk
Build → Build App Bundle(s) / APK(s) → **Build APK(s)**. Te da un archivo `app-debug.apk`
que puedes pasar al móvil e instalar.

## 5. Dentro de la app
Toca el ＋ y activa los permisos:
- **Accesibilidad** (obligatorio): Ajustes → Accesibilidad → Aplicaciones descargadas → Dynamical.
  Si sale gris, ve a Ajustes → Aplicaciones → Dynamical → ⋮ → "Permitir ajustes restringidos".
- Bluetooth, Batería sin restricciones, Inicio automático y Ventanas emergentes (Xiaomi).
- Al final, **Acceso a notificaciones** (música, llamadas, temporizador).

Truco Xiaomi: en Recientes mantén pulsada Dynamical y toca el candado.

En Ajustes → "Probar animaciones" puedes ver cada animación sin esperar.
