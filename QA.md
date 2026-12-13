# QA
Original v0.2 local engine tests: 13 passed. Original browser preview tested at 360x780. This GitHub import includes the same engine and tests, with equivalent UI source and a native lifecycle guard. CI verifies Android compilation, lint and signature if successful; native install, widget, real device connection and physical operation require testing. No live heater control.
## v0.3
CI includes the original 13 engine tests plus 5 structural widget tests, Android lint, compile and signature verification. Actual Samsung launcher sizing and native runtime need device testing. The demo/read-only safety boundary is unchanged.
