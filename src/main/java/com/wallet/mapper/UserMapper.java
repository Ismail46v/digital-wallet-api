package com.wallet.mapper;

import com.wallet.dto.response.UserResponse;
import com.wallet.entity.User;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface UserMapper {

    UserResponse toResponse(User user);
}