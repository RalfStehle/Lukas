<h1><img src="icon.svg" alt="Lukas app icon" width="96" align="absmiddle"> Lukas (Working Title)</h1>

Android Remote Control for Lego Powered Up.

## Control your Lego Powered Up Trains with Android

With this Android App you can...

* Control one or multiple Train Hubs 88009.
* Control one or multiple Technic Hubs 88012.
* Control the Duplo Train (Duplo Train Base) incl. sounds and light.
* Control Arduino-ESP32 if you have custom switches (using the Powered Up protocol).
* Control older LEGO Power Functions models (IR receiver 8884) via an ESP32 with an IR diode.
* Connect Lego remotes to train hubs, technic hubs or switches.

## Download

The ready-to-install app (APK) is available on the [Releases page](https://github.com/RalfStehle/Lukas/releases).
Download the latest `Lukas-x.y.apk` on your Android phone and open it. Android asks once to allow installing apps from this source.

## Supported Hubs

### Train Hub 88009

* Motor: slower / stop / faster
* Light 88005: darker / on-off / brighter
* Color and distance sensor 88007: shows the detected color, a blue mark stops the train
* Options menu:
  * Couple A+B: both motors in the same direction or mirrored (one motor runs backwards)
  * Limit speed to 100, 80 or 60 %
  * Choose the color of the hub light

### Technic Hub 88012

* Ports A–D detect automatically whether a motor, a light 88005 or a color and distance sensor 88007 is connected
* One control row per port: slower / stop / faster for motors, darker / on-off / brighter for lights
* Sensor values (color and distance) are shown on the card
* Tilt and acceleration of the hub's built-in sensor are shown on the card
* Options menu:
  * Couple A+B and C+D: off, same direction or mirrored
  * Choose the color of the hub light

### LEGO Power Functions (IR)

Older Power Functions models are controlled by infrared. Lukas sends the commands by Bluetooth to an ESP32 with an IR diode (ESPHome), which turns them into the IR signal of the LEGO remote 8879.

* The ESP32 is found by *Scan & Connect*; it has no card of its own and is disconnected from the app menu
* IR receivers cannot be detected, so each channel 1–4 is added from the app menu (*Add IR channel*); every channel has its own colour mark
* Each output (red / blue) has 7 speed steps forwards and backwards; the receiver keeps the speed until the next command
* Both outputs are always sent together, so both motors start at the same time
* Options menu:
  * Channel 1–4 (only free channels can be chosen)
  * Mode:
    * *Separate outputs*: one row for red, one for blue (two motors, or motor and light)
    * *Synchronize motors*: one row drives both motors together
    * *Navigation mode* for tracked vehicles: one row for speed, one for steering. While driving, every steering step makes the inner track one step slower; standing still, the vehicle turns on the spot
  * Reverse red / reverse blue, e.g. for a motor built in backwards
* With a Powered Up remote in navigation mode: one side for speed, the other side for steering, red button stops both motors, a short press on the green button drives straight on

The ESPHome package for the ESP32 is in [esphome/lego_pf.yaml](esphome/lego_pf.yaml).

## Connect Remotes

This app also works as a mediator between remotes and hubs. Instead of connecting remotes directly to the train you can decide which train is controlled by which remote with this app. This is helpful if multiple people play with trains and you want to control which person controls which train (e.g. if your kids are fighting to control the cool train).

Each port A–D of a Technic Hub can be assigned to a remote separately, as well as each Power Functions IR channel.

For emergencies there is also a button to stop all trains and motors immediately.

## Screenshot

<table>
  <tr>
    <td align="center"><img src="Screenshot_Devices.jpg" width="250"><br>Powered Up Devices</td>
    <td align="center"><img src="Screenshot_IR.jpg" width="250"><br>Power Functions Devices</td>
    <td align="center"><img src="Screenshot_Remotes.jpg" width="250"><br>Powered Up Remote</td>
  </tr>
</table>

## Links

These resources have been super helpful to implement this project:

* https://lego.github.io/lego-ble-wireless-protocol-docs/index.html
* https://github.com/corneliusmunz/legoino/blob/master/src/Lpf2HubEmulation.cpp
* https://punchthrough.com/android-ble-guide (The Ultimate Guide to Android Bluetooth Low Energy)
* https://medium.com/@martijn.van.welie (Martijn van Welie - Making Android BLE work)
* https://github.com/Cosmik42/BAP (The Brick Automation Project)

For the switches a custom MOC has been built and Arduino ESP32 is used as a controller: https://github.com/RalfStehle/Lego-Weichensteuerung#readme

## Extensions and Contributions

Feel welcome to contribute to the application. Just create an issue and provide a pull request.

Possible extensions are...

* Actions triggered by the color sensor on the Technic Hub (e.g. stop a motor at a color mark).
* Support for further hubs and sensors (e.g. Move Hub, SPIKE sensors).
