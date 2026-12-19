package com.novicebank.clearing.web;

import jakarta.validation.constraints.NotNull;

record OutageRequest(@NotNull Boolean active) {
}
