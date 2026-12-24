package com.ssafy.sobok.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.ssafy.sobok.domain.User;

@Mapper
public interface UserMapper {

    // 회원 등록
    int insertUser(User user);

    // 로그인 아이디로 회원 조회
    User findByLoginId(
        @Param("loginId") String loginId
    );

    // 회원 PK로 회원 조회
    User findById(
        @Param("userId") Long userId
    );
}