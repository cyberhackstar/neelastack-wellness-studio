"""Create a new managed production environment file without replacing any existing file."""
import argparse
import os
import re
import secrets
from pathlib import Path
from console import Registry, check


def prepare(root, slug, destination, media_root):
    check(re.fullmatch('[a-z][a-z0-9-]{1,36}',slug),'Invalid studio ID')
    studio=Registry(root).records().get(slug)
    check(studio and studio['slug']==slug,'Register the studio first')
    project='wellness-'+slug+'-production'
    media=media_root.resolve()/project
    policy=root.resolve()/'studios'/slug
    repo=Path(__file__).resolve().parent.parent
    for folder in (media,policy,destination.resolve()):
        check(not folder.is_relative_to(repo) and re.fullmatch(r'/[A-Za-z0-9_./-]+',str(folder)),
              'Use dedicated simple absolute paths outside the repository')
    check(not destination.exists() and not media.exists(),'Environment or media already exists')
    check(destination.parent.is_dir(),'Create the private environment folder first')
    check(not destination.resolve().is_relative_to(media) and not destination.resolve().is_relative_to(root.resolve())
          and not media.is_relative_to(root.resolve()),'Keep environment, registry and media separate')
    values={'MANAGED_STUDIO':slug,'POLICY_DIRECTORY':str(policy),'MEDIA_DIRECTORY':str(media),
            'ADMIN_EMAIL':studio['email'],'WEB_PORT':str(studio['port']),'PUBLIC_SITE_URL':'https://'+studio['domain'],
            'ADMIN_PASSWORD':secrets.token_urlsafe(32),'DB_PASSWORD':secrets.token_urlsafe(32)}
    template=(repo/'.env.example').read_text().splitlines()
    media.mkdir(mode=0o755,parents=True)
    media.chmod(0o755)
    try:
        with os.fdopen(os.open(destination,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),'w') as file:
            for line in template:
                name=line.partition('=')[0]
                print(name+'='+values.pop(name) if name in values else line,file=file)
            for name,value in values.items():
                print(name+'='+value,file=file)
    except BaseException:
        media.rmdir()
        raise


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('registry',type=Path)
    parser.add_argument('slug')
    parser.add_argument('environment',type=Path)
    parser.add_argument('media_root',type=Path)
    args=parser.parse_args()
    prepare(args.registry,args.slug,args.environment,args.media_root)
    print('Created private environment. Configure mail and provider credentials before validating the release.')
