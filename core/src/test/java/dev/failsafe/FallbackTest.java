/*
 * Copyright 2016 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License
 */
package dev.failsafe;

import dev.failsafe.event.ExecutionAttemptedEvent;
import dev.failsafe.function.CheckedConsumer;
import dev.failsafe.function.CheckedRunnable;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static dev.failsafe.testing.Asserts.assertThrows;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.mockito.Mockito.*;
import static org.testng.Assert.*;

@Test
public class FallbackTest {
  public void shouldRunFallbackOnlyAfterFailure() throws Throwable {
    CheckedRunnable recovery = mock(CheckedRunnable.class);
    FailsafeExecutor<String> executor = Failsafe.with(Fallback.<String>builder(recovery).build());

    assertEquals(executor.get(() -> "ok"), "ok");
    verifyNoInteractions(recovery);

    assertNull(executor.get(() -> {
      throw new IllegalStateException("primary failed");
    }));
    verify(recovery).run();
  }

  public void shouldPassHandledResultToBuilderConsumer() {
    List<ExecutionAttemptedEvent<? extends String>> events = new ArrayList<>();
    CheckedConsumer<ExecutionAttemptedEvent<? extends String>> recovery = events::add;
    Fallback<String> fallback = Fallback.builder(recovery).handleResult("unavailable").build();

    assertNull(Failsafe.with(fallback).get(() -> "unavailable"));
    assertEquals(events.size(), 1);
    assertEquals(events.get(0).getLastResult(), "unavailable");
    assertNull(events.get(0).getLastException());
  }

  public void shouldPassOriginalExceptionToConsumer() {
    List<ExecutionAttemptedEvent<? extends String>> events = new ArrayList<>();
    CheckedConsumer<ExecutionAttemptedEvent<? extends String>> recovery = events::add;
    Fallback<String> fallback = Fallback.of(recovery);
    IllegalStateException failure = new IllegalStateException("primary failed");

    assertNull(Failsafe.with(fallback).get(() -> {
      throw failure;
    }));
    assertEquals(events.size(), 1);
    assertSame(events.get(0).getLastException(), failure);
    assertNull(events.get(0).getLastResult());
  }

  public void shouldReplaceFailureWithExceptionFromBuilder() {
    IllegalStateException failure = new IllegalStateException("primary failed");
    IllegalArgumentException replacement = new IllegalArgumentException("recovery failed", failure);
    Fallback<String> fallback = Fallback.<String>builderOfException(event -> {
      assertSame(event.getLastException(), failure);
      return replacement;
    }).build();

    assertThrows(() -> Failsafe.with(fallback).get(() -> {
      throw failure;
    }), replacement);
  }

  public void shouldRejectNullExceptionFactory() {
    assertThrows(() -> Fallback.builderOfException(null), NullPointerException.class);
  }

  public void shouldUseStageSuppliedByBuilder() {
    Fallback<String> fallback = Fallback.builderOfStage(() -> CompletableFuture.completedFuture("recovered")).build();

    assertEquals(Failsafe.with(fallback).get(() -> {
      throw new IllegalStateException("primary failed");
    }), "recovered");
  }

  public void shouldPropagateFailureFromSuppliedStage() throws Exception {
    IllegalArgumentException recoveryFailure = new IllegalArgumentException("recovery failed");
    CompletableFuture<String> recovery = new CompletableFuture<>();
    recovery.completeExceptionally(recoveryFailure);
    Fallback<String> fallback = Fallback.ofStage(() -> recovery);

    CompletableFuture<String> result = Failsafe.with(fallback).getAsync(() -> {
      throw new IllegalStateException("primary failed");
    });
    assertSame(result.handle((value, error) -> error).get(5, SECONDS), recoveryFailure);
  }
}
