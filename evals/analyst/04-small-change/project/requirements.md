# Requirements

<!-- Approved. To change it, use: specloop requirements -->

## REQ-001: Create an account

A visitor can create an account with an email address and a password.

- REQ-001.1: An email address without an @ is refused with "Enter a valid email address".
- REQ-001.2: A password with fewer than 8 characters is refused with "Password too short".
- REQ-001.3: An email address that already has an account is refused with "This account exists".

## REQ-002: Sign in

A person with an account can sign in.

- REQ-002.1: The right email address and password open the page "My account".
- REQ-002.2: A wrong password shows "Wrong email address or password".
