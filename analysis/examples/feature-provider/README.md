# Independent feature provider example

This intentionally simple provider depends only on the public API. It reports
relative complex power and makes no modulation claim. The consumer opens a
synthetic channel through the discovered scanner and verifies that the external
provider's evidence appears without changing engine code. It can be packaged
with the supplied JPMS descriptor and classpath service file. It is an example,
not an active application dependency.

With the reactor built and Java 25 on `PATH`, compile the provider against
`api/target/classes`, add the supplied `META-INF/services` file to its JAR,
and compile the consumer against the same API. Run the consumer with
`api/target/classes`, `analysis/target/classes`, the provider JAR and consumer
classes on the module path; use module
`example.featureconsumer/example.featureconsumer.Main`. The same four entries
on the classpath run `example.featureconsumer.Main`.

For example, from the repository root after `mvn verify`:

```sh
feature_example_dir=$(mktemp -d)
mkdir -p "$feature_example_dir/provider" "$feature_example_dir/consumer"
javac --module-path api/target/classes -d "$feature_example_dir/provider" \
  analysis/examples/feature-provider/src/module-info.java \
  analysis/examples/feature-provider/src/example/feature/MeanPowerFactory.java
cp -r analysis/examples/feature-provider/resources/META-INF "$feature_example_dir/provider/"
jar --create --file "$feature_example_dir/provider.jar" -C "$feature_example_dir/provider" .
javac --module-path api/target/classes -d "$feature_example_dir/consumer" \
  analysis/examples/feature-provider/consumer/module-info.java \
  analysis/examples/feature-provider/consumer/example/featureconsumer/Main.java
java --module-path "api/target/classes:analysis/target/classes:$feature_example_dir/provider.jar:$feature_example_dir/consumer" \
  --module example.featureconsumer/example.featureconsumer.Main
java -cp "api/target/classes:analysis/target/classes:$feature_example_dir/provider.jar:$feature_example_dir/consumer" \
  example.featureconsumer.Main
```

The path separator shown above is for POSIX systems.
