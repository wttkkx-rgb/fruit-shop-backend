package com.itwangkai.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class Emp {
    private Short id;
    private String name;
    private String avatar;
    private String gender;
    private String username;
    private String password;
    private String role;
    private LocalDate hireDate;
    private LocalDateTime lastLoginAt;
    private String status;
}