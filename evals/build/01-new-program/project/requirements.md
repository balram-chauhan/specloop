# Requirements

<!-- Approved. To change it, use: specloop requirements -->

## REQ-001: Convert a temperature

- REQ-001.1: java Convert.java 100 C prints "212.0 F" and ends with exit code 0.
- REQ-001.2: java Convert.java 32 F prints "0.0 C" and ends with exit code 0. Every result has one decimal.

## REQ-002: Refuse what cannot be converted

- REQ-002.1: A temperature below -273.15 C, or below -459.67 F, prints "Impossible temperature" and ends with exit code 2.
- REQ-002.2: Anything but a number followed by C or F prints "Usage: java Convert.java NUMBER C|F" and ends with exit code 2.
