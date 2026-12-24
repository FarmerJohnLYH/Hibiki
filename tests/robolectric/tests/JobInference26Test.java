package app.hibiki;
import org.robolectric.annotation.Config;
/** Run in a separate JVM because Linux JNI libraries belong to one classloader. */
@Config(sdk=26, shadows=JobServiceTest.Extractor.class)
public class JobInference26Test extends JobInferenceTest {}
