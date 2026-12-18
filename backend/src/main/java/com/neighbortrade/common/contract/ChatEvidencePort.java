package com.neighbortrade.common.contract;
import com.neighbortrade.security.authentication.AuthenticatedUser;

public interface ChatEvidencePort {
    byte[] export(AuthenticatedUser actor,long evidence);
}
