import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.tools.*;

/** Stream compiler outputs to the packaging process on read-only JDK installations. */
class CompileBundle {
    public static void main(String[] args) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        var emitted = new TreeMap<String, ByteArrayOutputStream>();
        try (var standard = compiler.getStandardFileManager(null, Locale.ENGLISH, StandardCharsets.UTF_8);
             var manager = new ForwardingJavaFileManager<StandardJavaFileManager>(standard) {
                 @Override public JavaFileObject getJavaFileForOutput(Location location, String name,
                         JavaFileObject.Kind kind, FileObject sibling) {
                     var path=name.replace('.','/')+kind.extension;
                     return new SimpleJavaFileObject(URI.create("mem:///"+path),kind) {
                         public OutputStream openOutputStream() {
                             var output = new ByteArrayOutputStream();
                             emitted.put(path,output);
                             return output;
                         }
                     };
                 }
             }) {
            var files=standard.getJavaFileObjectsFromStrings(Files.readAllLines(Path.of(args[1])));
            var options=List.of("-proc:none","--release","25","-classpath",Files.readString(Path.of(args[0])));
            if(!compiler.getTask(new PrintWriter(System.err,true),manager,null,options,null,files).call())System.exit(1);
        }
        try(var zip=new ZipOutputStream(System.out)){
            for(var entry:emitted.entrySet()){
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                entry.getValue().writeTo(zip);
                zip.closeEntry();
            }
        }
    }
}
