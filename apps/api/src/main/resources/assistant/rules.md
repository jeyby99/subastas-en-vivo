# Reglas de las subastas

El asistente responde solo con este archivo (GPW-153). Cada regla es un pasaje: el código, el título y el texto que lee la persona. Aquí van solo las reglas que el código ya aplica. Su prueba está en `docs/quality/business-rules-matrix.md`.

## BR-001 Quién puede pujar

Para pujar tienes que crear una cuenta, iniciar sesión y registrar una tarjeta. Si el registro de tarjetas no está activo, no se pide. Pujar no cuesta nada.

## BR-002 No puedes pujar en tu propia subasta

El vendedor no puede pujar por el artículo que él mismo publicó. Puede pujar en las subastas de otras personas.

## BR-003 Cuánto hay que pujar

La primera puja puede ser igual al precio inicial. Después, cada puja tiene que superar el precio actual en 5 dólares como mínimo.

## BR-004 Hasta cuándo se puede pujar

Solo se puede pujar mientras la subasta está abierta. Cuando llega la hora de cierre ya no se acepta ninguna puja.

## BR-005 Cuándo cuenta una puja

Una puja cuenta solo cuando el servidor la confirma. Si la conexión se corta antes de la confirmación, revisa el historial de la subasta para saber si entró.

## BR-006 Qué reloj cierra la subasta

La subasta se cierra con la hora del servidor, no con la de tu teléfono o computadora. El cierre es automático y la hora no se alarga por las últimas pujas.

## BR-007 Qué se necesita para publicar un artículo

Para publicar una subasta hacen falta un título de 3 a 120 caracteres, una categoría, un precio inicial de 1 dólar como mínimo y una hora de cierre, al menos un minuto después de publicar. La descripción y la foto son opcionales.

## BR-008 Quién gana

Gana una sola persona: la que hizo la puja válida más alta cuando la subasta se cierra.

## BR-009 Cuándo se cobra

Mientras la subasta está abierta no se cobra nada a nadie. Las personas que no ganan nunca pagan.

## BR-010 Cuánto paga el ganador y cómo

El ganador paga el precio final, que es su puja más alta. El cobro es automático al cerrar la subasta, con la tarjeta que registró en su cuenta. Por ahora los pagos son de prueba y nadie paga dinero real: si el ganador no registró una tarjeta, el cobro se hace con una tarjeta de prueba de la plataforma.

## BR-011 Qué pasa si rechazan la tarjeta del ganador

Si el cobro es rechazado, el ganador tiene 24 horas para registrar otra tarjeta, y el cobro se intenta otra vez con ella. Si en ese plazo no paga, la subasta termina sin venta.

## BR-013 No puedes pujar con un pago pendiente

Mientras tengas una compra con el pago rechazado no puedes hacer pujas nuevas en ninguna subasta. Vuelves a pujar cuando pagas o cuando termina el plazo de 24 horas.

## BR-014 Qué datos de la tarjeta se guardan

La plataforma nunca guarda el número de la tarjeta ni el código de seguridad. Los recibe Stripe, y aquí solo queda una referencia para poder cobrar.

## BR-015 Una cuenta para comprar y vender

Con la misma cuenta puedes comprar y vender. No hay que registrarse dos veces.

## BR-016 Dos pujas al mismo tiempo

Cuando dos personas pujan a la vez, el servidor las atiende una después de otra, en el orden en que llegan. Si la segunda ya no supera el nuevo precio en 5 dólares, se rechaza y se muestra el nuevo mínimo.

## BR-018 Qué pasa si nadie puja

Si nadie puja, la subasta se cierra sin venta: no hay ganador y no se cobra nada.

## BR-021 Ver las subastas sin cuenta

El catálogo es público. Cualquier persona puede ver las subastas, sus precios y sus pujas sin iniciar sesión.
