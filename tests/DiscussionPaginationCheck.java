package com.ojtime.web.discussion;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.ojtime.web.discussion.dto.DiscussionDetailVO;
import com.ojtime.web.discussion.dto.DiscussionReplyVO;
import com.ojtime.web.discussion.entity.Discussion;
import com.ojtime.web.discussion.mapper.DiscussionReplyMapper;
import com.ojtime.web.reaction.ReactionService;
import com.ojtime.web.record.mapper.UserMapper;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;

import static org.mockito.Mockito.mock;

/** Use the real PostgreSQL mapper and pagination interceptor on an isolated fixture. */
public class DiscussionPaginationCheck {
    static void check(DiscussionDetailVO detail, Long... expected) {
        var ids = detail.getReplies().stream().map(DiscussionReplyVO::getId).toList();
        if (detail.getTotal() != 5 || !ids.equals(List.of(expected))) {
            throw new AssertionError("Unexpected total or reply order: " + detail.getTotal() + " " + ids);
        }
    }

    public static void main(String[] args) throws Exception {
        var source = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" + System.getenv("PGPORT")
                + "/ojtime_discussion", System.getProperty("user.name"), "");
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("""
                CREATE TABLE discussion_reply (
                  id bigint PRIMARY KEY, discussion_id bigint DEFAULT 1, author_id bigint DEFAULT 8,
                  parent_id bigint, deleted boolean DEFAULT false, created_at timestamptz DEFAULT now(),
                  content text DEFAULT 'reply', review_status text DEFAULT 'approved', review_label text,
                  review_reason text, reviewed_content text, review_engine text, reviewed_at timestamptz,
                  ai_review_allow boolean, ai_review_reason text, ai_reviewed_at timestamptz
                )
                """);
        // Five roots, including a tie and an older post with a higher id.
        jdbc.execute("INSERT INTO discussion_reply(id) VALUES (1),(2),(3),(4),(5)");
        jdbc.execute("UPDATE discussion_reply SET created_at = now() - interval '1 day' WHERE id = 5");
        jdbc.execute("INSERT INTO discussion_reply(id, parent_id) VALUES (6,4),(7,6),(8,4),(9,1)");
        jdbc.execute("INSERT INTO discussion_reply(id, review_status) VALUES (10,'pending'),(11,'rejected')");
        jdbc.execute("INSERT INTO discussion_reply(id, deleted) VALUES (12,true)");
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        var config = new MybatisConfiguration();
        config.addMapper(DiscussionReplyMapper.class);
        factory.setConfiguration(config);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        factory.setPlugins(interceptor);
        var mapper = new SqlSessionTemplate(factory.getObject()).getMapper(DiscussionReplyMapper.class);
        var support = new DiscussionSupport(null, mapper, mock(UserMapper.class), null, null,
                mock(ReactionService.class), null, null);
        var post = new Discussion();
        post.setId(1L);
        post.setAuthorId(8L);
        check(support.buildDetail(post, 1, 2), 5L, 1L, 9L);
        check(support.buildDetail(post, 1, 2, true), 4L, 3L, 6L, 7L, 8L);
        check(support.buildDetail(post, 2, 2, true), 2L, 1L, 9L);
        check(support.buildDetail(post, 3, 2, true), 5L);
        check(support.buildDetail(post, 4, 2, true));
        System.out.println("Discussion pagination PostgreSQL check passed");
    }
}
