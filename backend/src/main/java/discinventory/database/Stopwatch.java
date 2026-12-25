package discinventory.database;

import java.time.Duration;

/** Time passing, so that tests can wait 22 seconds without waiting. */
interface Stopwatch {

  Stopwatch REAL =
      new Stopwatch() {
        @Override
        public long nanos() {
          return System.nanoTime();
        }

        @Override
        public void pause(Duration time) throws InterruptedException {
          Thread.sleep(time);
        }
      };

  long nanos();

  void pause(Duration time) throws InterruptedException;
}
