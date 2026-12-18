package com.neighbortrade.module.user.service;
import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.user.repository.UserRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfileService {
    private final AccountAccessService access;
    private final UserRepository users;private final JdbcTemplate jdbc;private final SnowflakeIdGenerator ids;
    public ProfileService(UserRepository users,JdbcTemplate jdbc,SnowflakeIdGenerator ids,AccountAccessService access) { this.access=access;this.users=users;this.jdbc=jdbc;this.ids=ids; }
    @Transactional(readOnly=true) public Profile get(AuthenticatedUser actor) {
        var user=users.findById(actor.id()).orElseThrow(()->new ApiException(ErrorCode.UNAUTHORIZED));return new Profile(user.getDisplayName(),user.getBio());
    }
    @Transactional public Profile update(AuthenticatedUser actor,String name,String bio) {
        if(name==null || name.isBlank() || name.length()>100 || (bio!=null && bio.length()>500))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var user=users.findById(actor.id()).orElseThrow(()->new ApiException(ErrorCode.UNAUTHORIZED));
        if(!user.getDisplayName().equals(name.strip())){
            access.requireCapability(actor,"COMMUNICATION");
            com.neighbortrade.common.contract.PublicText.safe(name);
        }
        user.setDisplayName(name.strip());user.setBio(bio==null?null:bio.strip());users.saveAndFlush(user);
        jdbc.update("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES (?,'USER',?,'USER_PROFILE_UPDATED','USER',?,'Display name/bio updated; contact identifiers unchanged')",ids.nextId(),actor.id(),actor.id());return new Profile(user.getDisplayName(),user.getBio());
    }
    public record Profile(String displayName,String bio) { }
}
