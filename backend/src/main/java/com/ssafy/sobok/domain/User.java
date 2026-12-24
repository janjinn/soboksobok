package com.ssafy.sobok.domain;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class User {

    private Long userId;
    private String loginId;
    private String passwordHash;
    private Integer age;
    private LocalDateTime createdAt;
}