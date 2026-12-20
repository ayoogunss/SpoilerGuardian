package com.spoilerguardian.auth;

import com.spoilerguardian.user.Role;

record AccountResponse(long id, String username, Role role) {}
