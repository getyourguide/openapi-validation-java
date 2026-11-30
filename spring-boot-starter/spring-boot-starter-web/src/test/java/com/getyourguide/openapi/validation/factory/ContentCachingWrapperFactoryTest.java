package com.getyourguide.openapi.validation.factory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.getyourguide.openapi.validation.filter.BoundedContentCachingResponseWrapper;
import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

class ContentCachingWrapperFactoryTest {

    private static final int TEST_CACHE_LIMIT_BYTES = 1024;

    private final ContentCachingWrapperFactory factory = new ContentCachingWrapperFactory();

    @Test
    void usesAHundredMegabyteDefaultResponseCacheLimit() {
        assertThat(ContentCachingWrapperFactory.DEFAULT_RESPONSE_CACHE_LIMIT_BYTES).isEqualTo(100 * 1024 * 1024);
    }

    @Test
    void cachesASmallJsonResponseCompletely() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = factory.buildContentCachingResponseWrapper(response);
        var body = "{\"name\":\"GetYourGuide\"}".getBytes();

        cachingResponse.setContentType(MediaType.APPLICATION_JSON_VALUE);
        cachingResponse.getOutputStream().write(body);

        assertThat(cachingResponse.getContentSize()).isEqualTo(body.length);

        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentAsByteArray()).isEqualTo(body);
    }

    @Test
    void returnsTheSameWriterWhenGetWriterIsCalledMoreThanOnce() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = factory.buildContentCachingResponseWrapper(response);

        var writer = cachingResponse.getWriter();
        writer.write("GetYourGuide");

        assertThat(cachingResponse.getWriter()).isSameAs(writer);
    }

    @Test
    void explainsWhyTheOutputStreamCannotBeUsedAfterTheWriter() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = factory.buildContentCachingResponseWrapper(response);

        cachingResponse.getWriter();

        assertThatIllegalStateException()
            .isThrownBy(cachingResponse::getOutputStream)
            .withMessage(
                "This response is already being written as text. Continue using getWriter() instead of getOutputStream()."
            );
    }

    @Test
    void explainsWhyTheWriterCannotBeUsedAfterTheOutputStream() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = factory.buildContentCachingResponseWrapper(response);

        cachingResponse.getOutputStream();

        assertThatIllegalStateException()
            .isThrownBy(cachingResponse::getWriter)
            .withMessage(
                "This response is already being written as bytes. Continue using getOutputStream() instead of getWriter()."
            );
    }

    @Test
    void discardsUnflushedWriterContentWhenTheBufferIsReset() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = factory.buildContentCachingResponseWrapper(response);
        var writer = cachingResponse.getWriter();

        writer.write("old");
        cachingResponse.resetBuffer();
        writer.write("new");
        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentAsString()).isEqualTo("new");
    }

    @Test
    void setsTheContentLengthWhenCopyingACachedResponse() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = factory.buildContentCachingResponseWrapper(response);
        var body = "{\"name\":\"GetYourGuide\"}".getBytes();

        cachingResponse.getOutputStream().write(body);
        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentLength()).isEqualTo(body.length);
    }

    @Test
    void cachesAResponseAtTheLimitCompletely() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = boundedResponse(response);
        var body = new byte[TEST_CACHE_LIMIT_BYTES];

        cachingResponse.setContentType(MediaType.APPLICATION_JSON_VALUE);
        cachingResponse.getOutputStream().write(body);

        assertThat(cachingResponse.getContentSize()).isEqualTo(TEST_CACHE_LIMIT_BYTES);

        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentAsByteArray()).isEqualTo(body);
    }

    @Test
    void preservesContentLengthWhenItIsSetAsAHeader() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = factory.buildContentCachingResponseWrapper(response);
        var body = "{\"name\":\"GetYourGuide\"}".getBytes();

        cachingResponse.setHeader(HttpHeaders.CONTENT_LENGTH, String.valueOf(body.length));
        cachingResponse.getOutputStream().write(body);
        cachingResponse.copyBodyToResponse();

        assertThat(response.getHeader(HttpHeaders.CONTENT_LENGTH)).isEqualTo(String.valueOf(body.length));
        assertThat(response.getContentAsByteArray()).isEqualTo(body);
    }

    @Test
    void doesNotRetainMoreThanTheLimitWhenAResponseIsOneByteTooLarge() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = boundedResponse(response);
        var body = new byte[TEST_CACHE_LIMIT_BYTES + 1];

        cachingResponse.setContentType(MediaType.APPLICATION_JSON_VALUE);
        cachingResponse.getOutputStream().write(body);

        assertThat(cachingResponse.getContentSize()).isLessThanOrEqualTo(TEST_CACHE_LIMIT_BYTES);

        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentAsByteArray()).isEqualTo(body);
    }

    @Test
    void doesNotCacheALargeBinaryDownloadEvenWhenItsContentTypeIsSetAfterWrapping() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = boundedResponse(response);
        var body = new byte[TEST_CACHE_LIMIT_BYTES * 3];
        Arrays.fill(body, (byte) 7);

        cachingResponse.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        cachingResponse.getOutputStream().write(body);

        assertThat(cachingResponse.getContentSize()).isLessThanOrEqualTo(TEST_CACHE_LIMIT_BYTES);

        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentAsByteArray()).isEqualTo(body);
    }

    @Test
    void doesNotGrowPastTheLimitWhenALargeResponseArrivesInManyChunks() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = boundedResponse(response);
        var chunk = new byte[128];

        cachingResponse.setContentType(MediaType.APPLICATION_JSON_VALUE);
        for (var i = 0; i < 100; i++) {
            cachingResponse.getOutputStream().write(chunk);
        }

        assertThat(cachingResponse.getContentSize()).isLessThanOrEqualTo(TEST_CACHE_LIMIT_BYTES);

        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentAsByteArray()).hasSize(chunk.length * 100);
    }

    @Test
    void doesNotGrowPastTheLimitWhenALargeResponseIsWrittenThroughAWriter() throws IOException {
        var response = new MockHttpServletResponse();
        var cachingResponse = boundedResponse(response);
        var body = "x".repeat(TEST_CACHE_LIMIT_BYTES + 1);

        cachingResponse.setContentType(MediaType.APPLICATION_JSON_VALUE);
        cachingResponse.getWriter().write(body);

        assertThat(cachingResponse.getContentSize()).isLessThanOrEqualTo(TEST_CACHE_LIMIT_BYTES);

        cachingResponse.copyBodyToResponse();

        assertThat(response.getContentAsString()).isEqualTo(body);
    }

    private static BoundedContentCachingResponseWrapper boundedResponse(MockHttpServletResponse response) {
        return new BoundedContentCachingResponseWrapper(response, TEST_CACHE_LIMIT_BYTES);
    }
}
