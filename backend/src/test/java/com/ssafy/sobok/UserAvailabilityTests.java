package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.ssafy.sobok.domain.User;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.UserMapper;
import com.ssafy.sobok.mapper.GoalMapper;
import com.ssafy.sobok.service.UserService;

class UserAvailabilityTests {
    @Test
    void returnsAvailabilityWithoutModifyingTheAccount() {
        var mapper = mock(UserMapper.class);
        var service = new UserService(mapper, mock(GoalMapper.class), mock(PasswordEncoder.class));
        assertTrue(service.isLoginIdAvailable("new_user"));
        when(mapper.findByLoginId("used_user")).thenReturn(new User());
        assertFalse(service.isLoginIdAvailable("used_user"));
        verify(mapper).findByLoginId("new_user");
        verify(mapper).findByLoginId("used_user");
        verifyNoMoreInteractions(mapper);
    }
    @Test
    void rejectsInvalidIdsBeforeQueryingTheDatabase() {
        var mapper = mock(UserMapper.class);
        var service = new UserService(mapper, mock(GoalMapper.class), mock(PasswordEncoder.class));
        for (String id : new String[] {null, "", "abc", "user name", "한글아이디", "a".repeat(51)}) {
            assertEquals("INVALID_LOGIN_ID", assertThrows(ApiException.class,
                    () -> service.isLoginIdAvailable(id)).getCode());
        }
        verifyNoInteractions(mapper);
    }
}
